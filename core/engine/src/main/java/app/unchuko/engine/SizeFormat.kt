package app.unchuko.engine

import app.unchuko.engine.model.VideoFormat
import kotlin.math.roundToInt

/**
 * Formats a byte size as a human-readable string.
 * Uses 1024-based units.
 *
 * @param bytes The size in bytes, or null
 * @return Formatted string like "~310 MB" or "~1.2 GB", or "Size unknown" if null
 */
fun formatSize(bytes: Long?): String {
    if (bytes == null) return "Size unknown"

    val gib = 1024L * 1024 * 1024
    val mib = 1024L * 1024

    return if (bytes >= gib) {
        val gb = bytes.toDouble() / gib
        "~%.1f GB".format(gb)
    } else {
        val mb = (bytes.toDouble() / mib).roundToInt()
        "~$mb MB"
    }
}

/**
 * Returns the display label for a video format.
 * 2160p → "2160p · 4K", others → "<height>p"
 */
fun VideoFormat.label(): String {
    return when (height) {
        2160 -> "2160p · 4K"
        1440 -> "1440p"
        else -> "${height}p"
    }
}

/**
 * Returns the detail line for a video format.
 * Example: "H.264 · MP4 · 60 fps" or "VP9 · WEBM" (fps omitted when null)
 * " · HDR" appended when hdr is true
 */
fun VideoFormat.detailLine(): String {
    val parts = mutableListOf<String>()
    parts.add(codec)
    parts.add(ext.uppercase())
    if (fps != null) {
        parts.add("$fps fps")
    }
    if (hdr) {
        parts.add("HDR")
    }
    return parts.joinToString(" · ")
}
