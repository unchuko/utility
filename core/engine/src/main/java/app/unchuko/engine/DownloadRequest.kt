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
    val cacheDir: String? = null
)
