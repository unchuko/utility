package app.unchuko.player

import androidx.media3.common.PlaybackException
import kotlin.math.min

/** A playback failure the video screen explains (instead of a silent black screen). */
data class PlaybackIssue(val kind: Kind, val formatLabel: String? = null) {
    enum class Kind {
        /** No decoder on this phone can handle the file's codec/resolution. */
        UnsupportedFormat,
    }

    val message: String
        get() = when (kind) {
            Kind.UnsupportedFormat ->
                if (formatLabel != null) "This video's format ($formatLabel) isn't supported by this phone"
                else "This video's format isn't supported by this phone"
        }

    companion object {
        /** Decoder/capability error codes → an issue; any other error → null (not ours to explain). */
        fun from(errorCode: Int, formatLabel: String? = null): PlaybackIssue? = when (errorCode) {
            PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
            -> PlaybackIssue(Kind.UnsupportedFormat, formatLabel)
            else -> null
        }

        /** "4K VP9", "1080p H.264", "VP9" (size unknown); null when nothing is known. */
        fun formatLabel(mime: String?, width: Int, height: Int): String? {
            val codec = when (mime) {
                DecoderSupport.VP9 -> "VP9"
                DecoderSupport.VP8 -> "VP8"
                DecoderSupport.AVC -> "H.264"
                DecoderSupport.HEVC -> "HEVC"
                DecoderSupport.AV1 -> "AV1"
                null -> null
                else -> mime.substringAfterLast('/').uppercase()
            }
            val short = if (width > 0 && height > 0) min(width, height) else height
            val size = when {
                short <= 0 -> null
                short >= 4320 -> "8K"
                short >= 2160 -> "4K"
                else -> "${short}p"
            }
            return listOfNotNull(size, codec).joinToString(" ").ifEmpty { null }
        }
    }
}
