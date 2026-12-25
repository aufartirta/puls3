package app.puls3.news.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class ClusterSource(
    @SerialName("source_name") val sourceName: String,
    val url: String
)

@Serializable
data class FeedItemJson(
    val id: String,
    val title: String,
    val url: String,
    @SerialName("source_name") val sourceName: String,
    @SerialName("source_category") val sourceCategory: String = "portal",
    @SerialName("published_at") val publishedAt: String,
    @SerialName("summary_bullets") val summaryBullets: List<String> = emptyList(),
    val tags: List<String> = emptyList(),
    @SerialName("importance_score") val importanceScore: Int = 5,
    @SerialName("cluster_sources") val clusterSources: List<ClusterSource> = emptyList(),
    @SerialName("has_embedding") val hasEmbedding: Boolean = false
)

@Serializable
data class FeedPayload(
    @SerialName("generated_at") val generatedAt: String = "",
    val version: Int = 1,
    @SerialName("retention_days") val retentionDays: Int = 30,
    @SerialName("article_count") val articleCount: Int = 0,
    val items: List<FeedItemJson> = emptyList()
)

@Serializable
data class EmbeddingsPayload(
    @SerialName("generated_at") val generatedAt: String = "",
    val model: String = "gemini-embedding-001",
    val dimensions: Int = 256,
    val encoding: String = "float32_le_base64",
    val vectors: Map<String, String> = emptyMap()
)

data class ArticleItem(
    val id: String,
    val title: String,
    val url: String,
    val sourceName: String,
    val sourceCategory: String,
    val publishedAt: String,
    val publishedEpochMs: Long,
    val summaryBullets: List<String>,
    val tags: List<String>,
    val importanceScore: Int,
    val clusterSources: List<ClusterSource>,
    val origin: String = "cloud",
    val isBookmarked: Boolean = false,
    val matchScorePercent: Int? = null
)

val PULS3_TAGS = listOf(
    "All",
    "LLM",
    "Agents",
    "Open Source",
    "Hardware",
    "Research",
    "Business",
    "Tools",
    "Security"
)
