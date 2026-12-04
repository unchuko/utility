package app.unchuko.data.entities

import androidx.room.Entity
import androidx.room.PrimaryKey

enum class MediaKind { Video, Audio }

@Entity(tableName = "library_items")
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
