package com.yuta4k.companion.data

import androidx.room.*
import kotlinx.coroutines.flow.Flow

object Status {
    const val QUEUED = "QUEUED"
    const val DOWNLOADING = "DOWNLOADING"
    const val PAUSED = "PAUSED"
    const val FAILED = "FAILED"
    const val COMPLETED = "COMPLETED"
}

/**
 * One row per download. The stream URL is deliberately NOT stored (it embeds the account
 * credentials); it is rebuilt from the encrypted store when a transfer starts or resumes.
 * A file is only listed as "completed" when status == COMPLETED, which is set only after the
 * byte count was verified, so partial files are never presented as finished.
 */
@Entity(tableName = "downloads", indices = [Index(value = ["dupKey"], unique = true)])
data class DownloadItem(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val dupKey: String,
    val kind: String,              // "movie" | "series"
    val title: String,
    val seriesTitle: String? = null,
    val season: Int? = null,
    val episode: Int? = null,
    val streamId: String,
    val ext: String,
    val tmdbId: String? = null,
    val year: String? = null,
    val treeUri: String? = null,
    val fileUri: String? = null,
    val status: String = Status.QUEUED,
    val totalBytes: Long = 0,
    val downloadedBytes: Long = 0,
    val createdAt: Long = System.currentTimeMillis(),
    val completedAt: Long? = null,
    val positionMs: Long = 0,
    val subWanted: String? = null, // language to auto-fetch after the video completes
    val subUri: String? = null,
    val subFmt: String? = null,
    val subLang: String? = null,
    val error: String? = null
)

@Dao
interface DownloadDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insert(i: DownloadItem): Long
    @Query("SELECT * FROM downloads WHERE id=:id") suspend fun get(id: Long): DownloadItem?
    @Query("SELECT * FROM downloads WHERE (dupKey = :prefix OR dupKey LIKE :prefix || '#%') AND status != 'FAILED' LIMIT 1")
    suspend fun findActiveOrDone(prefix: String): DownloadItem?
    @Query("SELECT * FROM downloads ORDER BY createdAt DESC") fun observeAll(): Flow<List<DownloadItem>>
    @Query("SELECT * FROM downloads WHERE id=:id") fun observe(id: Long): Flow<DownloadItem?>
    @Query("SELECT * FROM downloads WHERE status IN ('DOWNLOADING','QUEUED')") suspend fun interrupted(): List<DownloadItem>

    @Query("UPDATE downloads SET status=:s, error=:e WHERE id=:id") suspend fun setStatus(id: Long, s: String, e: String?)
    @Query("UPDATE downloads SET fileUri=:u WHERE id=:id") suspend fun setFile(id: Long, u: String)
    @Query("UPDATE downloads SET downloadedBytes=:d, totalBytes=:t WHERE id=:id") suspend fun progress(id: Long, d: Long, t: Long)
    @Query("UPDATE downloads SET status='COMPLETED', error=NULL, downloadedBytes=:size, totalBytes=:size, completedAt=:at WHERE id=:id")
    suspend fun complete(id: Long, size: Long, at: Long)
    @Query("UPDATE downloads SET positionMs=:p WHERE id=:id") suspend fun setPosition(id: Long, p: Long)
    @Query("UPDATE downloads SET subUri=:u, subFmt=:f, subLang=:l WHERE id=:id") suspend fun setSubtitle(id: Long, u: String?, f: String?, l: String?)
    @Query("DELETE FROM downloads WHERE id=:id") suspend fun delete(id: Long)
}

@Database(entities = [DownloadItem::class], version = 1, exportSchema = false)
abstract class AppDb : RoomDatabase() {
    abstract fun dao(): DownloadDao
}
