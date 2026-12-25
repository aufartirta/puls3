package app.puls3.news.data.repository

import android.content.Context
import android.util.Base64
import app.puls3.news.data.local.ArticleEntity
import app.puls3.news.data.local.BookmarkEntity
import app.puls3.news.data.local.CustomSourceEntity
import app.puls3.news.data.local.EmbeddingEntity
import app.puls3.news.data.local.NotifiedIdEntity
import app.puls3.news.data.local.Puls3Database
import app.puls3.news.data.local.SettingsStore
import app.puls3.news.data.model.ArticleItem
import app.puls3.news.data.model.ClusterSource
import app.puls3.news.data.remote.FeedClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

data class SyncOutcome(
    val syncedCount: Int,
    val customSyncedCount: Int,
    val newBreaking: List<ArticleItem>,
    val errorMessage: String? = null
)

class Puls3Repository(context: Context) {
    private val db = Puls3Database.getInstance(context)
    private val dao = db.dao()
    val settingsStore = SettingsStore(context)
    private val client = FeedClient()
    private val json = Json { ignoreUnknownKeys = true }

    fun observeFeedArticles(): Flow<List<ArticleItem>> =
        combine(dao.observeArticles(), dao.observeBookmarkIds()) { articles, bmIds ->
            val bmSet = bmIds.toSet()
            articles.map { it.toDomain(isBookmarked = it.id in bmSet) }
        }

    fun observeBookmarks(): Flow<List<ArticleItem>> =
        dao.observeBookmarks().combine(dao.observeBookmarkIds()) { list, _ ->
            list.map { it.toDomain() }
        }

    fun observeCustomSources(): Flow<List<CustomSourceEntity>> = dao.observeCustomSources()

    suspend fun getTopHeadlines(limit: Int): List<ArticleItem> {
        return dao.getTopArticles(limit).map { it.toDomain(isBookmarked = false) }
    }

    suspend fun syncAll(): SyncOutcome = withContext(Dispatchers.IO) {
        val settings = settingsStore.getSettings()
        val apiKey = settingsStore.getGeminiApiKey()
        val existingIds = dao.getAllArticleIds().toSet()
        var cloudCount = 0
        var customCount = 0
        var errorMsg: String? = null

        // 1. Cloud feed
        if (!settings.feedUrl.contains("YOUR_GITHUB_USERNAME")) {
            runCatching {
                val payload = client.fetchCloudFeed(settings.feedUrl)
                val entities = payload.items.map { item ->
                    val epoch = FeedClient.parseTimestampEpochMs(item.publishedAt)
                    val bullets = item.summaryBullets.ifEmpty { listOf(item.title) }
                    val tags = item.tags.ifEmpty { listOf("LLM") }
                    ArticleEntity(
                        id = item.id,
                        title = item.title,
                        url = item.url,
                        sourceName = item.sourceName,
                        sourceCategory = item.sourceCategory,
                        publishedAt = item.publishedAt,
                        publishedEpochMs = epoch,
                        bulletsJson = json.encodeToString(bullets),
                        tagsJson = json.encodeToString(tags),
                        importanceScore = item.importanceScore,
                        clusterSourcesJson = json.encodeToString(item.clusterSources),
                        origin = "cloud",
                        searchableText = (bullets + tags).joinToString(" ")
                    )
                }
                if (entities.isNotEmpty()) {
                    dao.upsertArticles(entities)
                    cloudCount = entities.size
                }

                val cutoffMs = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(30)
                dao.deleteOldCloudArticles(cutoffMs)

                // Embeddings
                val embPayload = client.fetchCloudEmbeddings(settings.feedUrl)
                if (embPayload != null && embPayload.vectors.isNotEmpty()) {
                    val embEntities = embPayload.vectors.mapNotNull { (id, b64) ->
                        runCatching {
                            EmbeddingEntity(id, Base64.decode(b64, Base64.DEFAULT))
                        }.getOrNull()
                    }
                    if (embEntities.isNotEmpty()) {
                        dao.upsertEmbeddings(embEntities)
                    }
                }
                dao.pruneOrphanEmbeddings()
            }.onFailure { err ->
                errorMsg = err.message ?: "Failed to sync cloud feed"
            }
        } else {
            errorMsg = "Set your GitHub Pages feed URL in Settings"
        }

        // 2. Hybrid Custom RSS (on-device using optional Gemini key)
        val customSources = dao.getEnabledCustomSources()
        for (src in customSources) {
            runCatching {
                val rawItems = client.fetchRssItems(src.url, maxItems = 4)
                val newItems = rawItems.filter { it.id !in existingIds }
                val entities = newItems.map { raw ->
                    val ai = if (apiKey.isNotBlank()) {
                        runCatching { client.summarizeCustomItem(raw, apiKey) }.getOrNull()
                    } else null
                    val bullets = ai?.summaryBullets?.takeIf { it.isNotEmpty() } ?: listOf(
                        raw.snippet.take(180),
                        "Fetched directly on-device from ${src.name}.",
                        if (apiKey.isBlank()) "Add Gemini API key in Settings for AI bullet summaries." else "Open original article for full details."
                    )
                    val tags = ai?.tags?.takeIf { it.isNotEmpty() } ?: listOf("Tools")
                    val score = ai?.importanceScore ?: 5
                    ArticleEntity(
                        id = raw.id,
                        title = raw.title,
                        url = raw.url,
                        sourceName = src.name,
                        sourceCategory = "custom",
                        publishedAt = raw.publishedAtIso,
                        publishedEpochMs = raw.publishedEpochMs,
                        bulletsJson = json.encodeToString(bullets),
                        tagsJson = json.encodeToString(tags),
                        importanceScore = score,
                        clusterSourcesJson = "[]",
                        origin = "custom",
                        searchableText = (bullets + tags).joinToString(" ")
                    )
                }
                if (entities.isNotEmpty()) {
                    dao.upsertArticles(entities)
                    customCount += entities.size
                }
            }
        }

        // Update sync timestamp label in WIB
        val wibTime = ZonedDateTime.now(ZoneId.of("Asia/Jakarta"))
            .format(DateTimeFormatter.ofPattern("HH:mm"))
        settingsStore.setLastSyncLabel("Updated $wibTime WIB")

        // Identify un-notified breaking news (score > threshold)
        val notifiedSet = dao.getNotifiedIds().toSet()
        val breakingCandidates = if (settings.breakingEnabled) {
            dao.getAllArticles()
                .filter { it.importanceScore > settings.breakingThreshold && it.id !in notifiedSet }
                .map { it.toDomain(isBookmarked = false) }
        } else emptyList()

        SyncOutcome(
            syncedCount = cloudCount,
            customSyncedCount = customCount,
            newBreaking = breakingCandidates,
            errorMessage = if (cloudCount == 0 && customCount == 0) errorMsg else null
        )
    }

    suspend fun markNotified(ids: List<String>) {
        if (ids.isEmpty()) return
        dao.insertNotifiedIds(ids.map { NotifiedIdEntity(it) })
    }

    suspend fun searchArticles(query: String): Pair<List<ArticleItem>, Boolean> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        val allArticles = dao.getAllArticles()
        val savedSet = allArticles.filter { dao.isBookmarked(it.id) }.map { it.id }.toSet()

        if (trimmed.isEmpty()) {
            return@withContext allArticles.map { it.toDomain(it.id in savedSet) } to settingsStore.getSettings().hasGeminiKey
        }

        val apiKey = settingsStore.getGeminiApiKey()
        if (apiKey.isNotBlank()) {
            val qVec = client.embedQuery(trimmed, apiKey)
            val storedEmbeddings = dao.getAllEmbeddings()
            if (qVec != null && storedEmbeddings.isNotEmpty()) {
                val articleMap = allArticles.associateBy { it.id }
                val ranked = storedEmbeddings.mapNotNull { emb ->
                    val article = articleMap[emb.articleId] ?: return@mapNotNull null
                    val vec = bytesToFloatArray(emb.vectorBytes)
                    val sim = dotProduct(qVec, vec)
                    if (sim < 0.28f) return@mapNotNull null
                    val pct = (sim * 100f).toInt().coerceIn(50, 99)
                    article.toDomain(article.id in savedSet, matchScorePercent = pct) to sim
                }.sortedByDescending { it.second }.take(30).map { it.first }

                if (ranked.isNotEmpty()) {
                    return@withContext ranked to true
                }
            }
        }

        // Local FTS4 fallback
        val sanitized = trimmed
            .replace(Regex("[^a-zA-Z0-9\\s]"), " ")
            .trim()
            .split(Regex("\\s+"))
            .filter { it.isNotBlank() }
            .joinToString(" ") { "$it*" }

        val matches = if (sanitized.isNotBlank()) {
            runCatching { dao.searchFts(sanitized) }.getOrElse {
                allArticles.filter {
                    it.title.contains(trimmed, ignoreCase = true) ||
                        it.searchableText.contains(trimmed, ignoreCase = true) ||
                        it.sourceName.contains(trimmed, ignoreCase = true)
                }
            }
        } else emptyList()

        matches.map { it.toDomain(it.id in savedSet) } to false
    }

    suspend fun toggleBookmark(article: ArticleItem) = withContext(Dispatchers.IO) {
        if (dao.isBookmarked(article.id)) {
            dao.deleteBookmark(article.id)
        } else {
            dao.insertBookmark(
                BookmarkEntity(
                    id = article.id,
                    title = article.title,
                    url = article.url,
                    sourceName = article.sourceName,
                    sourceCategory = article.sourceCategory,
                    publishedAt = article.publishedAt,
                    publishedEpochMs = article.publishedEpochMs,
                    bulletsJson = json.encodeToString(article.summaryBullets),
                    tagsJson = json.encodeToString(article.tags),
                    importanceScore = article.importanceScore,
                    clusterSourcesJson = json.encodeToString(article.clusterSources),
                    origin = article.origin,
                    savedAtEpochMs = System.currentTimeMillis()
                )
            )
        }
    }

    suspend fun addCustomSource(url: String) = withContext(Dispatchers.IO) {
        val clean = url.trim()
        if (clean.isBlank()) return@withContext
        val name = clean.removePrefix("https://").removePrefix("http://").substringBefore("/").ifBlank { "Custom Feed" }
        dao.upsertCustomSource(CustomSourceEntity(url = clean, name = name))
    }

    suspend fun removeCustomSource(source: CustomSourceEntity) = withContext(Dispatchers.IO) {
        dao.deleteCustomSource(source.url)
        dao.deleteCustomArticlesBySource(source.name)
    }

    private fun bytesToFloatArray(bytes: ByteArray): FloatArray {
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
        val arr = FloatArray(buf.remaining())
        buf.get(arr)
        return arr
    }

    private fun dotProduct(a: FloatArray, b: FloatArray): Float {
        val len = minOf(a.size, b.size)
        var sum = 0f
        for (i in 0 until len) sum += a[i] * b[i]
        return sum
    }

    private fun ArticleEntity.toDomain(isBookmarked: Boolean, matchScorePercent: Int? = null): ArticleItem {
        val bullets = runCatching { json.decodeFromString<List<String>>(bulletsJson) }.getOrDefault(emptyList())
        val tags = runCatching { json.decodeFromString<List<String>>(tagsJson) }.getOrDefault(emptyList())
        val clusters = runCatching { json.decodeFromString<List<ClusterSource>>(clusterSourcesJson) }.getOrDefault(emptyList())
        return ArticleItem(
            id = id,
            title = title,
            url = url,
            sourceName = sourceName,
            sourceCategory = sourceCategory,
            publishedAt = publishedAt,
            publishedEpochMs = publishedEpochMs,
            summaryBullets = bullets,
            tags = tags,
            importanceScore = importanceScore,
            clusterSources = clusters,
            origin = origin,
            isBookmarked = isBookmarked,
            matchScorePercent = matchScorePercent
        )
    }

    private fun BookmarkEntity.toDomain(): ArticleItem {
        val bullets = runCatching { json.decodeFromString<List<String>>(bulletsJson) }.getOrDefault(emptyList())
        val tags = runCatching { json.decodeFromString<List<String>>(tagsJson) }.getOrDefault(emptyList())
        val clusters = runCatching { json.decodeFromString<List<ClusterSource>>(clusterSourcesJson) }.getOrDefault(emptyList())
        return ArticleItem(
            id = id,
            title = title,
            url = url,
            sourceName = sourceName,
            sourceCategory = sourceCategory,
            publishedAt = publishedAt,
            publishedEpochMs = publishedEpochMs,
            summaryBullets = bullets,
            tags = tags,
            importanceScore = importanceScore,
            clusterSources = clusters,
            origin = origin,
            isBookmarked = true
        )
    }
}
