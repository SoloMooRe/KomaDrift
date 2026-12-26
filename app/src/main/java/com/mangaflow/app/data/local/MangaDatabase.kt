package com.mangaflow.app.data.local

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.mangaflow.app.data.model.ContentType
import com.mangaflow.app.data.model.LibraryCategory
import com.mangaflow.app.data.model.MangaItem
import com.mangaflow.app.data.model.MangaLanguage
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "library_manga")
data class LibraryMangaEntity(
    @PrimaryKey val uniqueKey: String,
    val sourceId: String,
    val sourceName: String,
    val mangaId: String,
    val title: String,
    val altTitle: String = "",
    val coverUrl: String,
    val localCoverPath: String? = null,
    val languageCode: String,
    val contentTypeKey: String = ContentType.MANGA.key,
    val categoryKey: String,
    val description: String = "",
    val author: String = "",
    val status: String = "",
    val genresCsv: String = "",
    val extraRef: String = "",
    val inLibrary: Boolean = true,
    val addedAt: Long = System.currentTimeMillis(),
    val lastReadAt: Long = 0L,
    val lastReadChapterId: String? = null,
    val lastReadChapterTitle: String? = null,
    val trackNewChapters: Boolean = false,
    val lastKnownChapterCount: Int = 0,
    val newChaptersCount: Int = 0
) {
    fun toMangaItem(): MangaItem = MangaItem(
        sourceId = sourceId,
        sourceName = sourceName,
        id = mangaId,
        title = title,
        altTitle = altTitle,
        coverUrl = localCoverPath?.takeIf { it.isNotBlank() } ?: coverUrl,
        language = MangaLanguage.entries.firstOrNull { it.code == languageCode } ?: MangaLanguage.RU,
        contentType = contentType,
        status = status,
        extraRef = extraRef
    )

    val category: LibraryCategory
        get() = LibraryCategory.fromKey(categoryKey)

    val contentType: ContentType
        get() = ContentType.fromKey(contentTypeKey)
}

@Entity(tableName = "chapter_progress")
data class ChapterProgressEntity(
    @PrimaryKey val chapterKey: String,
    val mangaKey: String,
    val chapterId: String,
    val lastPage: Int = 0,
    val totalPages: Int = 0,
    val isRead: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "downloaded_chapters")
data class DownloadedChapterEntity(
    @PrimaryKey val chapterKey: String,
    val mangaKey: String,
    val sourceId: String,
    val mangaId: String,
    val mangaTitle: String,
    val chapterId: String,
    val chapterTitle: String,
    val chapterNumber: String,
    val chapterVolume: String,
    val languageCode: String,
    val contentTypeKey: String = ContentType.MANGA.key,
    val directoryPath: String,
    val pageCount: Int,
    val sizeBytes: Long,
    val downloadedAt: Long = System.currentTimeMillis()
) {
    val contentType: ContentType
        get() = ContentType.fromKey(contentTypeKey)
}

@Dao
interface LibraryDao {
    @Query("SELECT * FROM library_manga WHERE inLibrary = 1 ORDER BY lastReadAt DESC, addedAt DESC")
    fun observeLibrary(): Flow<List<LibraryMangaEntity>>

    @Query("SELECT * FROM library_manga")
    fun observeAllEntries(): Flow<List<LibraryMangaEntity>>

    @Query("SELECT * FROM library_manga WHERE inLibrary = 1 ORDER BY lastReadAt DESC, addedAt DESC")
    suspend fun getAllLibraryOnce(): List<LibraryMangaEntity>

    @Query("SELECT * FROM library_manga WHERE uniqueKey = :uniqueKey LIMIT 1")
    fun observeManga(uniqueKey: String): Flow<LibraryMangaEntity?>

    @Query("SELECT * FROM library_manga WHERE uniqueKey = :uniqueKey LIMIT 1")
    suspend fun getManga(uniqueKey: String): LibraryMangaEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: LibraryMangaEntity)

    @Query("UPDATE library_manga SET categoryKey = :categoryKey, inLibrary = 1 WHERE uniqueKey = :uniqueKey")
    suspend fun updateCategory(uniqueKey: String, categoryKey: String)

    @Query("UPDATE library_manga SET inLibrary = 0 WHERE uniqueKey = :uniqueKey")
    suspend fun removeFromLibrary(uniqueKey: String)

    @Query("UPDATE library_manga SET lastReadAt = :timestamp, lastReadChapterId = :chapterId, lastReadChapterTitle = :chapterTitle WHERE uniqueKey = :uniqueKey")
    suspend fun updateLastRead(uniqueKey: String, timestamp: Long, chapterId: String, chapterTitle: String)

    @Query("UPDATE library_manga SET localCoverPath = :path WHERE uniqueKey = :uniqueKey")
    suspend fun updateLocalCover(uniqueKey: String, path: String)

    @Query("SELECT * FROM library_manga WHERE trackNewChapters = 1")
    suspend fun getTrackedForNewChapters(): List<LibraryMangaEntity>

    @Query("UPDATE library_manga SET trackNewChapters = :track, lastKnownChapterCount = :knownCount, newChaptersCount = :newCount WHERE uniqueKey = :uniqueKey")
    suspend fun updateChapterTracking(uniqueKey: String, track: Boolean, knownCount: Int, newCount: Int)

    @Query("UPDATE library_manga SET newChaptersCount = :newCount WHERE uniqueKey = :uniqueKey")
    suspend fun updateNewChaptersCount(uniqueKey: String, newCount: Int)
}

@Dao
interface ProgressDao {
    @Query("SELECT * FROM chapter_progress WHERE mangaKey = :mangaKey")
    fun observeForManga(mangaKey: String): Flow<List<ChapterProgressEntity>>

    @Query("SELECT * FROM chapter_progress WHERE chapterKey = :chapterKey LIMIT 1")
    suspend fun getProgress(chapterKey: String): ChapterProgressEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: ChapterProgressEntity)
}

@Dao
interface DownloadDao {
    @Query("SELECT * FROM downloaded_chapters ORDER BY downloadedAt DESC")
    fun observeAll(): Flow<List<DownloadedChapterEntity>>

    @Query("SELECT * FROM downloaded_chapters WHERE mangaKey = :mangaKey ORDER BY downloadedAt DESC")
    fun observeForManga(mangaKey: String): Flow<List<DownloadedChapterEntity>>

    @Query("SELECT * FROM downloaded_chapters WHERE mangaKey = :mangaKey ORDER BY downloadedAt DESC")
    suspend fun getForManga(mangaKey: String): List<DownloadedChapterEntity>

    @Query("SELECT * FROM downloaded_chapters WHERE chapterKey = :chapterKey LIMIT 1")
    suspend fun getByChapterKey(chapterKey: String): DownloadedChapterEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: DownloadedChapterEntity)

    @Query("DELETE FROM downloaded_chapters WHERE chapterKey = :chapterKey")
    suspend fun deleteByChapterKey(chapterKey: String)

    @Query("DELETE FROM downloaded_chapters WHERE mangaKey = :mangaKey")
    suspend fun deleteForManga(mangaKey: String)
}

@Database(
    entities = [
        LibraryMangaEntity::class,
        ChapterProgressEntity::class,
        DownloadedChapterEntity::class
    ],
    version = 3,
    exportSchema = false
)
abstract class MangaDatabase : RoomDatabase() {
    abstract fun libraryDao(): LibraryDao
    abstract fun progressDao(): ProgressDao
    abstract fun downloadDao(): DownloadDao

    companion object {
        @Volatile
        private var INSTANCE: MangaDatabase? = null

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE library_manga ADD COLUMN trackNewChapters INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE library_manga ADD COLUMN lastKnownChapterCount INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE library_manga ADD COLUMN newChaptersCount INTEGER NOT NULL DEFAULT 0")
            }
        }

        fun getInstance(context: Context): MangaDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    MangaDatabase::class.java,
                    "mangaflow.db"
                )
                    .addMigrations(MIGRATION_2_3)
                    .fallbackToDestructiveMigration()
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
