package app.puls3.news.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Fts4
import androidx.room.PrimaryKey

@Entity(tableName = "articles")
data class ArticleEntity(
    @PrimaryKey val id: String,
    val title: String,
    val url: String,
    val sourceName: String,
    val sourceCategory: String,
    val publishedAt: String,
    val publishedEpochMs: Long,
    val bulletsJson: String,
    val tagsJson: String,
    val importanceScore: Int,
    val clusterSourcesJson: String,
    val origin: String,
    val searchableText: String
)

@Fts4(contentEntity = ArticleEntity::class)
@Entity(tableName = "articles_fts")
data class ArticleFtsEntity(
    val title: String,
    val sourceName: String,
    val searchableText: String
)

@Entity(tableName = "article_embeddings")
data class EmbeddingEntity(
    @PrimaryKey @ColumnInfo(name = "article_id") val articleId: String,
    @ColumnInfo(typeAffinity = ColumnInfo.BLOB) val vectorBytes: ByteArray
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is EmbeddingEntity) return false
        return articleId == other.articleId && vectorBytes.contentEquals(other.vectorBytes)
    }

    override fun hashCode(): Int = 31 * articleId.hashCode() + vectorBytes.contentHashCode()
}

@Entity(tableName = "bookmarks")
data class BookmarkEntity(
    @PrimaryKey val id: String,
    val title: String,
    val url: String,
    val sourceName: String,
    val sourceCategory: String,
    val publishedAt: String,
    val publishedEpochMs: Long,
    val bulletsJson: String,
    val tagsJson: String,
    val importanceScore: Int,
    val clusterSourcesJson: String,
    val origin: String,
    val savedAtEpochMs: Long
)

@Entity(tableName = "custom_sources")
data class CustomSourceEntity(
    @PrimaryKey val url: String,
    val name: String,
    val enabled: Boolean = true,
    val addedAtEpochMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "notified_ids")
data class NotifiedIdEntity(
    @PrimaryKey val id: String,
    val notifiedAtEpochMs: Long = System.currentTimeMillis()
)
