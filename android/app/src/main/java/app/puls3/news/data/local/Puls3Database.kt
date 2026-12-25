package app.puls3.news.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        ArticleEntity::class,
        ArticleFtsEntity::class,
        EmbeddingEntity::class,
        BookmarkEntity::class,
        CustomSourceEntity::class,
        NotifiedIdEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class Puls3Database : RoomDatabase() {
    abstract fun dao(): Puls3Dao

    companion object {
        @Volatile
        private var INSTANCE: Puls3Database? = null

        fun getInstance(context: Context): Puls3Database {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    Puls3Database::class.java,
                    "puls3.db"
                ).fallbackToDestructiveMigration().build().also { INSTANCE = it }
            }
        }
    }
}
