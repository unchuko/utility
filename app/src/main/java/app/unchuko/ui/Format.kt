package app.unchuko.ui

import app.unchuko.data.entities.LibraryItem
import app.unchuko.engine.formatSize
import app.unchuko.engine.siteDisplayName
import java.util.Locale

/** Exact size for totals ("18.2 GB", "310 MB"): formatSize without its "~" estimate marker. */
fun displaySize(bytes: Long): String = formatSize(bytes).removePrefix("~")

/** "3:05" / "1:02:03"; empty when unknown. */
fun formatDuration(sec: Int?): String {
    if (sec == null || sec < 0) return ""
    val h = sec / 3600
    val m = (sec % 3600) / 60
    val s = sec % 60
    return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
    else String.format(Locale.US, "%d:%02d", m, s)
}

/** "https://www.youtube.com/watch?v=abc" → "youtube.com/watch?v=abc", capped for one line. */
fun shortUrl(url: String, max: Int = 40): String {
    val s = url.substringAfter("://").removePrefix("www.").removePrefix("m.")
    return if (s.length > max) s.take(max - 1) + "…" else s
}

fun LibraryItem.cardMeta(): String = listOf(formatLabel, displaySize(sizeBytes)).filter { it.isNotBlank() }
    .joinToString(" · ")

/** List-row subtitle: "Uploader · 3:05"; either part left out when unknown. */
fun LibraryItem.rowSubtitle(): String = listOf(uploader.orEmpty(), formatDuration(durationSec))
    .filter { it.isNotBlank() }.joinToString(" · ")

fun LibraryItem.sourceLabel(): String = siteDisplayName(site)
