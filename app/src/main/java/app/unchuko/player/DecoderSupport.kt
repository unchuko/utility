package app.unchuko.player

import android.media.MediaCodecList
import app.unchuko.engine.model.VideoFormat
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt

/** One decoder's limits for one mime: an Android-free view of `MediaCodecInfo.VideoCapabilities`. */
fun interface DecoderCaps {
    /** [fps] null = unknown frame rate (size check only). */
    fun supports(width: Int, height: Int, fps: Double?): Boolean
}

/**
 * Can this phone decode a video? Mirrors Media3's renderer check: playable if *any* decoder for the mime
 * handles the size (and rate, when known), in either orientation (vertical videos). Results are cached.
 */
class DecoderSupport(private val capsFor: (mime: String) -> List<DecoderCaps>) {
    private data class Key(val mime: String, val width: Int, val height: Int, val fps: Double?)

    private val caps = ConcurrentHashMap<String, List<DecoderCaps>>()
    private val results = ConcurrentHashMap<Key, Boolean>()

    fun canDecode(mime: String, width: Int, height: Int, fps: Double?): Boolean =
        results.getOrPut(Key(mime, width, height, fps)) {
            val decoders = caps.getOrPut(mime) { capsFor(mime) }
            decoders.any { it.supports(width, height, fps) || it.supports(height, width, fps) }
        }

    /**
     * True when the format plays here, or when we can't tell (unknown codec label, no height): only a sure
     * "no" marks a row. A missing width is derived from the height at 16:9 ([vertical] = 9:16).
     */
    fun canPlay(format: VideoFormat, vertical: Boolean = false): Boolean {
        val mime = mimeForCodec(format.codec) ?: return true
        if (format.height <= 0) return true
        val width = format.width?.takeIf { it > 0 } ?: derivedWidth(format.height, vertical)
        return canDecode(mime, width, format.height, format.fps?.takeIf { it > 0 }?.toDouble())
    }

    companion object {
        const val VP9 = "video/x-vnd.on2.vp9"
        const val VP8 = "video/x-vnd.on2.vp8"
        const val AVC = "video/avc"
        const val HEVC = "video/hevc"
        const val AV1 = "video/av01"

        /** yt-dlp codec label ("H.264", "VP9", "AV1", raw "hvc1.1…") → MediaCodec mime; null if unknown. */
        fun mimeForCodec(codec: String): String? {
            val c = codec.trim().lowercase(Locale.ROOT)
            return when {
                c == "h.264" || c == "h264" || c.startsWith("avc") -> AVC
                c.startsWith("vp9") || c.startsWith("vp09") -> VP9
                c.startsWith("vp8") -> VP8
                c == "av1" || c.startsWith("av01") -> AV1
                c == "hevc" || c == "h.265" || c == "h265" || c.startsWith("hvc1") || c.startsWith("hev1") -> HEVC
                else -> null
            }
        }

        /** Width for a height at 16:9 (or 9:16 when [vertical]), rounded to even. */
        fun derivedWidth(height: Int, vertical: Boolean = false): Int {
            val w = if (vertical) height * 9.0 / 16 else height * 16.0 / 9
            return ((w / 2).roundToInt() * 2)
        }

        /** The real device: every non-encoder in `MediaCodecList(REGULAR_CODECS)` that handles [mime]. */
        fun androidCaps(mime: String): List<DecoderCaps> = try {
            MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
                .filter { info -> !info.isEncoder && info.supportedTypes.any { it.equals(mime, ignoreCase = true) } }
                .mapNotNull { info -> runCatching { info.getCapabilitiesForType(mime).videoCapabilities }.getOrNull() }
                .map { vc ->
                    DecoderCaps { w, h, fps ->
                        try {
                            if (fps != null) vc.areSizeAndRateSupported(w, h, fps) else vc.isSizeSupported(w, h)
                        } catch (e: IllegalArgumentException) {
                            false
                        }
                    }
                }
        } catch (e: RuntimeException) {
            // Codec list unreadable: we can't tell, so don't flag anything.
            listOf(DecoderCaps { _, _, _ -> true })
        }
    }
}
