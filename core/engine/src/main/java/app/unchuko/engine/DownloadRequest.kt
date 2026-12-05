package app.unchuko.engine

import kotlinx.serialization.Serializable
import kotlinx.serialization.SerialName

@Serializable
sealed interface Selection {
    @Serializable
    @SerialName("best")
    data object Best : Selection

    @Serializable
    @SerialName("video")
    data class Video(val formatId: String, val height: Int, val ext: String) : Selection

    @Serializable
    @SerialName("audio")
    data class Audio(val formatId: String, val ext: String) : Selection

    @Serializable
    @SerialName("mp3")
    data class AudioMp3(val bitrateKbps: Int = 320) : Selection
}

@Serializable
data class TrimRange(val startSec: Int, val endSec: Int)

@Serializable
data class DownloadRequest(
    val url: String,
    val selection: Selection,
    val subtitlesLang: String? = null,
    val trim: TrimRange? = null,
    val outputDir: String,
    val cookiesPath: String? = null,
    val cacheDir: String? = null,
    /** For [Selection.Best]: the tallest video this phone decodes per codec; null = no limit (old behaviour). */
    val videoCap: DeviceVideoCap? = null,
)

/** Max decodable height per codec (null = this phone can't decode that codec). */
@Serializable
data class DeviceVideoCap(val avc: Int? = null, val vp9: Int? = null, val av1: Int? = null) {
    val maxHeight: Int? get() = listOfNotNull(avc, vp9, av1).maxOrNull()
}
