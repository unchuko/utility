package app.unchuko.engine.model

data class MediaInfo(
    val url: String,
    val id: String,
    val title: String,
    val uploader: String?,
    val site: String,
    val durationSec: Int?,
    val thumbnailUrl: String?,
    val videoFormats: List<VideoFormat>,
    val audioFormats: List<AudioFormat>,
    val subtitleLangs: List<String>,
    val isPlaylist: Boolean = false,
    val entries: List<PlaylistEntry> = emptyList()
)

data class VideoFormat(
    val formatId: String,
    val height: Int,
    val fps: Int?,
    val codec: String,
    val ext: String,
    val hdr: Boolean,
    val sizeBytes: Long?,
    val sizeIsEstimate: Boolean,
    val hasAudio: Boolean,
    /** Pixel width when yt-dlp reports it (null = unknown). */
    val width: Int? = null,
    /** Exact frame rate (29.97) when known; [fps] is the rounded display value. */
    val frameRate: Double? = null,
)

data class AudioFormat(
    val formatId: String,
    val abrKbps: Int?,
    val codec: String,
    val ext: String,
    val sizeBytes: Long?,
    val sizeIsEstimate: Boolean
)

data class PlaylistEntry(
    val url: String,
    val title: String,
    val durationSec: Int?,
    val id: String = "",
    val thumbnailUrl: String? = null,
    /** Entry's uploader/channel, if the flat listing has it (YouTube Music albums do). */
    val uploader: String? = null,
)
