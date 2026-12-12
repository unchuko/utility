package app.unchuko.data.entities

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

enum class MediaKind { Video, Audio }

/** Indexed on mediaId and sourceUrl: the share sheet looks items up by them ("already in your library"). */
@Entity(tableName = "library_items", indices = [Index("mediaId"), Index("sourceUrl")])
data class LibraryItem(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sourceUrl: String,
    val mediaId: String,
    val title: String,
    val uploader: String?,
    val site: String,
    val kind: MediaKind,
    val contentUri: String,
    val thumbnailUri: String?,
    val durationSec: Int?,
    val sizeBytes: Long,
    val formatLabel: String,
    val addedAt: Long,
    val isHidden: Boolean = false,
    val resumePositionMs: Long = 0
)
