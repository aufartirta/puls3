package app.puls3.news.data.remote

import android.util.Xml
import app.puls3.news.data.model.EmbeddingsPayload
import app.puls3.news.data.model.FeedPayload
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.xmlpull.v1.XmlPullParser
import java.io.StringReader
import java.security.MessageDigest
import java.time.Instant
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit
import kotlin.math.sqrt

data class RawRssItem(
    val id: String,
    val title: String,
    val url: String,
    val snippet: String,
    val publishedAtIso: String,
    val publishedEpochMs: Long
)

@Serializable
data class GeminiSummaryResult(
    @SerialName("summary_bullets") val summaryBullets: List<String> = emptyList(),
    val tags: List<String> = listOf("LLM"),
    @SerialName("importance_score") val importanceScore: Int = 5
)

@Serializable
private data class GeminiGenerateResponse(
    val candidates: List<GeminiCandidate> = emptyList()
)

@Serializable
private data class GeminiCandidate(
    val content: GeminiContent? = null
)

@Serializable
private data class GeminiContent(
    val parts: List<GeminiPart> = emptyList()
)

@Serializable
private data class GeminiPart(
    val text: String = ""
)

@Serializable
private data class GeminiEmbedResponse(
    val embedding: GeminiEmbeddingValues? = null
)

@Serializable
private data class GeminiEmbeddingValues(
    val values: List<Float> = emptyList()
)

class FeedClient {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .build()

    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    suspend fun fetchCloudFeed(feedUrl: String): FeedPayload = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url(feedUrl)
            .header("User-Agent", "Puls3Android/1.0")
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) error("Feed HTTP ${resp.code}")
            val body = resp.body?.string().orEmpty()
            json.decodeFromString(FeedPayload.serializer(), body)
        }
    }

    suspend fun fetchCloudEmbeddings(feedUrl: String): EmbeddingsPayload? = withContext(Dispatchers.IO) {
        val embUrl = if (feedUrl.endsWith("feed.json")) {
            feedUrl.removeSuffix("feed.json") + "embeddings.json"
        } else {
            return@withContext null
        }
        runCatching {
            val req = Request.Builder()
                .url(embUrl)
                .header("User-Agent", "Puls3Android/1.0")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching null
                val body = resp.body?.string().orEmpty()
                json.decodeFromString(EmbeddingsPayload.serializer(), body)
            }
        }.getOrNull()
    }

    suspend fun fetchRssItems(rssUrl: String, maxItems: Int = 5): List<RawRssItem> = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url(rssUrl)
            .header("User-Agent", "Puls3Android/1.0")
            .build()
        val xml = client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) error("RSS HTTP ${resp.code}")
            resp.body?.string().orEmpty()
        }
        parseRssOrAtom(xml, maxItems)
    }

    private fun parseRssOrAtom(xml: String, maxItems: Int): List<RawRssItem> {
        val items = mutableListOf<RawRssItem>()
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(StringReader(xml))

        var insideItem = false
        var tagName = ""
        var title = ""
        var link = ""
        var snippet = ""
        var pubDate = ""

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT && items.size < maxItems) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    tagName = parser.name.lowercase()
                    if (tagName == "item" || tagName == "entry") {
                        insideItem = true
                        title = ""
                        link = ""
                        snippet = ""
                        pubDate = ""
                    } else if (insideItem && tagName == "link") {
                        val href = parser.getAttributeValue(null, "href")
                        if (!href.isNullOrBlank()) {
                            link = href.trim()
                        }
                    }
                }
                XmlPullParser.TEXT -> {
                    if (insideItem) {
                        val text = parser.text?.trim().orEmpty()
                        if (text.isNotEmpty()) {
                            when (tagName) {
                                "title" -> if (title.isEmpty()) title = stripHtml(text)
                                "link" -> if (link.isEmpty()) link = text
                                "description", "summary", "content" -> if (snippet.isEmpty()) snippet = stripHtml(text).take(900)
                                "pubdate", "published", "updated" -> if (pubDate.isEmpty()) pubDate = text
                            }
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    val endName = parser.name.lowercase()
                    if (endName == "item" || endName == "entry") {
                        if (title.isNotBlank() && link.isNotBlank()) {
                            val epoch = parseTimestampEpochMs(pubDate)
                            items += RawRssItem(
                                id = "custom_${sha256Short(link)}",
                                title = title,
                                url = link,
                                snippet = snippet.ifBlank { title },
                                publishedAtIso = Instant.ofEpochMilli(epoch).toString(),
                                publishedEpochMs = epoch
                            )
                        }
                        insideItem = false
                    }
                    tagName = ""
                }
            }
            event = parser.next()
        }
        return items
    }

    suspend fun summarizeCustomItem(item: RawRssItem, apiKey: String): GeminiSummaryResult = withContext(Dispatchers.IO) {
        val url = "https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash-lite:generateContent?key=$apiKey"
        val prompt = """
            Summarize this tech/AI article into valid JSON only:
            {"summary_bullets":["...","...","..."],"tags":["LLM"],"importance_score":5}
            Rules:
            - EXACTLY 3 crisp English bullets (core news, why it matters, impact/key detail).
            - tags: 1-2 from ["LLM","Agents","Open Source","Hardware","Research","Business","Tools","Security"].
            - importance_score: integer 1-10.
            Title: ${item.title}
            Content: ${item.snippet}
        """.trimIndent()

        val payload = buildJsonObject {
            put("contents", kotlinx.serialization.json.buildJsonArray {
                add(buildJsonObject {
                    put("parts", kotlinx.serialization.json.buildJsonArray {
                        add(buildJsonObject { put("text", prompt) })
                    })
                })
            })
            putJsonObject("generationConfig") {
                put("responseMimeType", "application/json")
                put("temperature", 0.2)
            }
        }.toString()

        val req = Request.Builder()
            .url(url)
            .post(payload.toRequestBody(jsonMedia))
            .build()

        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) error("Gemini HTTP ${resp.code}")
            val body = resp.body?.string().orEmpty()
            val gen = json.decodeFromString(GeminiGenerateResponse.serializer(), body)
            val text = gen.candidates.firstOrNull()?.content?.parts?.firstOrNull()?.text.orEmpty()
            json.decodeFromString(GeminiSummaryResult.serializer(), text)
        }
    }

    suspend fun embedQuery(query: String, apiKey: String): FloatArray? = withContext(Dispatchers.IO) {
        val url = "https://generativelanguage.googleapis.com/v1beta/models/gemini-embedding-001:embedContent?key=$apiKey"
        val payload = buildJsonObject {
            put("model", "models/gemini-embedding-001")
            putJsonObject("content") {
                put("parts", kotlinx.serialization.json.buildJsonArray {
                    add(buildJsonObject { put("text", query) })
                })
            }
            put("taskType", "RETRIEVAL_QUERY")
            put("outputDimensionality", 256)
        }.toString()

        runCatching {
            val req = Request.Builder()
                .url(url)
                .post(payload.toRequestBody(jsonMedia))
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching null
                val body = resp.body?.string().orEmpty()
                val res = json.decodeFromString(GeminiEmbedResponse.serializer(), body)
                val vals = res.embedding?.values.orEmpty()
                if (vals.isEmpty()) return@runCatching null
                val arr = FloatArray(vals.size) { vals[it] }
                normalize(arr)
            }
        }.getOrNull()
    }

    private fun normalize(vec: FloatArray): FloatArray {
        var sumSq = 0.0
        for (v in vec) sumSq += v * v
        val norm = sqrt(sumSq).toFloat().takeIf { it > 1e-8f } ?: 1f
        return FloatArray(vec.size) { vec[it] / norm }
    }

    private fun stripHtml(raw: String): String =
        raw.replace(Regex("<[^>]*>"), " ").replace(Regex("\\s+"), " ").trim()

    private fun sha256Short(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(14)
    }

    companion object {
        fun parseTimestampEpochMs(raw: String): Long {
            if (raw.isBlank()) return System.currentTimeMillis()
            runCatching { return Instant.parse(raw).toEpochMilli() }
            runCatching { return ZonedDateTime.parse(raw, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli() }
            runCatching { return ZonedDateTime.parse(raw, DateTimeFormatter.ISO_DATE_TIME).toInstant().toEpochMilli() }
            return System.currentTimeMillis()
        }
    }
}
