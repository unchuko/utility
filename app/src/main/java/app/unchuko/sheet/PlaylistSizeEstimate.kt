package app.unchuko.sheet

import app.unchuko.engine.Selection
import app.unchuko.engine.model.PlaylistEntry

/**
 * Instant total-size ESTIMATE for a playlist selection, with no network: flat listings carry durations, not
 * formats, so size = Σ duration × a typical bitrate for the preset. MP3 is exact (we encode at 320 kbps); every
 * other rate below is a rough average of what sites serve, and real files can be well off (codec, motion, the
 * site's own encodes). All the tiers live here so they're tuned in one place.
 *
 * Units: kbps are 1000 bit/s, so bytes = seconds × kbps × 1000 / 8 exactly. The line shows them with
 * formatFree, binary units like the free space beside it (and the rest of the app), so "≈ 1.7 GB" is
 * 1.75 GiB = 1.875 billion bytes: same units on both sides, the over-free check compares raw bytes.
 */
object PlaylistSizeEstimate {
    /** Best on a music site (audio-only listings): ~160 kbps m4a/opus. */
    const val MUSIC_BEST_KBPS = 160

    /**
     * Best by height tier → typical video + audio kbps (an estimate), ascending. Best goes to the tallest tier
     * the phone decodes (its videoCap); uncapped means the top tier.
     */
    val BEST_KBPS_BY_HEIGHT: List<Pair<Int, Int>> = listOf(
        480 to 1_200,
        720 to 2_500,
        1080 to 5_000,
        1440 to 9_000,
        2160 to 20_000,
    )

    /** Tallest tier ≤ [maxHeight] (null = uncapped = top tier); below the lowest tier, the lowest. */
    fun bestVideoKbps(maxHeight: Int?): Int {
        if (maxHeight == null) return BEST_KBPS_BY_HEIGHT.last().second
        return BEST_KBPS_BY_HEIGHT.lastOrNull { it.first <= maxHeight }?.second ?: BEST_KBPS_BY_HEIGHT.first().second
    }

    /** kbps for a playlist [selection] (Best or MP3, see FormatSheetViewModel.playlistSelection). */
    fun kbpsFor(selection: Selection, maxHeight: Int?, musicSite: Boolean): Int = when (selection) {
        is Selection.AudioMp3 -> selection.bitrateKbps
        is Selection.Audio -> MUSIC_BEST_KBPS
        Selection.Best, is Selection.Video -> if (musicSite) MUSIC_BEST_KBPS else bestVideoKbps(maxHeight)
    }

    /** [bytes] for the entries with a duration; [unknown] entries had none. */
    data class Estimate(val bytes: Long, val unknown: Int)

    /** O(chosen). */
    fun estimate(entries: List<PlaylistEntry>, chosen: Iterable<Int>, kbps: Int): Estimate {
        var seconds = 0L
        var unknown = 0
        for (i in chosen) {
            val d = entries.getOrNull(i)?.durationSec
            if (d == null || d <= 0) unknown++ else seconds += d
        }
        return Estimate(seconds * kbps * 1000 / 8, unknown)
    }

    /**
     * The action bar's detail and whether it's a warning: "≈ 1.2 GB · 41 GB free", "≈ 300 MB +2 unknown · 41 GB
     * free", "Size unknown · 41 GB free", or (warning, not a block: it's an estimate) "Not enough space — needs
     * ≈ 52 GB, 41 GB free". Nothing selected: just "41 GB free". [free] null (couldn't be read): the free part
     * is left out and there is no warning.
     */
    fun line(estimate: Estimate, count: Int, free: Long?): Pair<String, Boolean> {
        val freeText = free?.let { "${FormatSheetViewModel.formatFree(it)} free" }
        fun withFree(text: String) = listOfNotNull(text, freeText).joinToString(" · ")
        if (count == 0) return (freeText ?: "") to false
        if (estimate.bytes == 0L && estimate.unknown > 0) return withFree("Size unknown") to false
        val size = "≈ ${FormatSheetViewModel.formatFree(estimate.bytes)}" +
            if (estimate.unknown > 0) " +${estimate.unknown} unknown" else ""
        return if (free != null && estimate.bytes > free) "Not enough space — needs $size, $freeText" to true
        else withFree(size) to false
    }
}
