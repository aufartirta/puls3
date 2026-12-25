package app.puls3.news.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface Puls3Dao {
    @Query("SELECT * FROM articles ORDER BY publishedEpochMs DESC")
    fun observeArticles(): Flow<List<ArticleEntity>>

    @Query("SELECT * FROM articles ORDER BY publishedEpochMs DESC")
    suspend fun getAllArticles(): List<ArticleEntity>

    @Query("SELECT * FROM articles ORDER BY publishedEpochMs DESC LIMIT :limit")
    suspend fun getTopArticles(limit: Int): List<ArticleEntity>

    @Query("SELECT * FROM articles WHERE id = :id LIMIT 1")
    suspend fun getArticleById(id: String): ArticleEntity?

    @Query("SELECT id FROM articles")
    suspend fun getAllArticleIds(): List<String>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertArticles(items: List<ArticleEntity>)

    @Query("DELETE FROM articles WHERE origin = 'cloud' AND publishedEpochMs < :cutoffMs")
    suspend fun deleteOldCloudArticles(cutoffMs: Long)

    @Query("DELETE FROM articles WHERE origin = 'custom' AND sourceName = :sourceName")
    suspend fun deleteCustomArticlesBySource(sourceName: String)

    @Query(
        """
        SELECT articles.* FROM articles
        JOIN articles_fts ON articles.rowid = articles_fts.docid
        WHERE articles_fts MATCH :ftsQuery
        ORDER BY articles.publishedEpochMs DESC
        LIMIT 80
        """
    )
    suspend fun searchFts(ftsQuery: String): List<ArticleEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertEmbeddings(items: List<EmbeddingEntity>)

    @Query("SELECT * FROM article_embeddings")
    suspend fun getAllEmbeddings(): List<EmbeddingEntity>

    @Query("DELETE FROM article_embeddings WHERE article_id NOT IN (SELECT id FROM articles)")
    suspend fun pruneOrphanEmbeddings()

    // Bookmarks (permanent offline snapshots)
    @Query("SELECT * FROM bookmarks ORDER BY savedAtEpochMs DESC")
    fun observeBookmarks(): Flow<List<BookmarkEntity>>

    @Query("SELECT id FROM bookmarks")
    fun observeBookmarkIds(): Flow<List<String>>

    @Query("SELECT EXISTS(SELECT 1 FROM bookmarks WHERE id = :id)")
    suspend fun isBookmarked(id: String): Boolean

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBookmark(item: BookmarkEntity)

    @Query("DELETE FROM bookmarks WHERE id = :id")
    suspend fun deleteBookmark(id: String)

    // Custom RSS Sources
    @Query("SELECT * FROM custom_sources ORDER BY addedAtEpochMs DESC")
    fun observeCustomSources(): Flow<List<CustomSourceEntity>>

    @Query("SELECT * FROM custom_sources WHERE enabled = 1")
    suspend fun getEnabledCustomSources(): List<CustomSourceEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCustomSource(source: CustomSourceEntity)

    @Query("DELETE FROM custom_sources WHERE url = :url")
    suspend fun deleteCustomSource(url: String)

    // Notified Breaking News tracking
    @Query("SELECT id FROM notified_ids")
    suspend fun getNotifiedIds(): List<String>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertNotifiedIds(ids: List<NotifiedIdEntity>)
}
