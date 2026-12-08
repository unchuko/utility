package app.unchuko.data.entities

import androidx.room.Entity
import androidx.room.PrimaryKey

enum class TaskState { Queued, Running, Paused, Done, Failed }

@Entity(tableName = "download_tasks")
data class DownloadTask(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val url: String,
    val title: String,
    val site: String,
    val thumbnailUrl: String?,
    val requestJson: String,
    val state: TaskState,
    val progress: Float = 0f,
    val statusLine: String = "",
    val errorKind: String? = null,
    val libraryItemId: Long? = null,
    val createdAt: Long,
    val isHidden: Boolean = false,
    /** Redacted yt-dlp/exception text for a Failed task (≤ ~2 KB); null otherwise. Shown under "Technical details". */
    val errorDetail: String? = null,
    /** The item's own uploader/artist (a playlist entry's, else the playlist's); null if unknown or queued before v4. */
    val uploader: String? = null,
)
