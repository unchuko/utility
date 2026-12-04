package app.unchuko.player

import android.util.Rational
import androidx.media3.common.C
import app.unchuko.data.entities.LibraryItem
import app.unchuko.engine.siteDisplayName
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Available playback speeds, in cycle order. */
val SPEEDS: List<Float> = listOf(1f, 1.25f, 1.5f, 2f, 0.5f, 0.75f)

/** Returns the next speed in the [SPEEDS] cycle. Values not in [SPEEDS] return 1f. */
fun nextSpeed(current: Float): Float {
    val index = SPEEDS.indexOf(current)
    return if (index >= 0) SPEEDS[(index + 1) % SPEEDS.size] else 1f
}

/** Seek step in milliseconds (10 seconds). */
const val SEEK_STEP_MS = 10_000L

/**
 * Returns the target position after seeking [deltaMs] from [positionMs].
 * Clamps to 0..durationMs when duration is known; only clamps at 0 when duration is unknown or ≤ 0.
 */
fun seekTarget(positionMs: Long, deltaMs: Long, durationMs: Long): Long {
    val target = positionMs + deltaMs
    return when {
        durationMs > 0 && durationMs != C.TIME_UNSET -> target.coerceIn(0, durationMs)
        else -> target.coerceAtLeast(0)
    }
}

/**
 * Returns the next subtitle in the cycle: null (off) → first → … → last → null.
 * Returns null for empty [options].
 */
fun nextSubtitle(options: List<String>, selected: String?): String? {
    if (options.isEmpty()) return null
    if (selected == null) return options.first()
    val index = options.indexOf(selected)
    return if (index >= 0 && index < options.lastIndex) options[index + 1] else null
}

/**
 * Returns the PiP aspect ratio for the given dimensions.
 * Zero dimensions default to 16:9. Clamps to 100:239 … 239:100.
 */
fun pipAspect(width: Int, height: Int): Rational {
    if (width <= 0 || height <= 0) return Rational(16, 9)

    // Calculate the clamped aspect ratio
    val aspectRatio = width.toDouble() / height.toDouble()
    val minAspect = 100.0 / 239.0  // ~0.418
    val maxAspect = 239.0 / 100.0  // 2.39

    return when {
        aspectRatio < minAspect -> Rational(100, 239)
        aspectRatio > maxAspect -> Rational(239, 100)
        else -> Rational(width, height)
    }
}

/**
 * Formats a playback speed for display: "1.0×", "1.25×", etc.
 */
fun speedLabel(speed: Float): String {
    // Format with enough precision, then strip trailing zeros (but keep .0 for whole numbers)
    val formatted = "%.2f".format(Locale.US, speed).trimEnd('0')
    return if (formatted.endsWith('.')) "${formatted}0×" else "$formatted×"
}

/** "YouTube · <uploader> · 1080p · Saved Dec 2". */
internal fun metaLine(item: LibraryItem, locale: Locale = Locale.getDefault()): String = listOfNotNull(
    siteDisplayName(item.site),
    item.uploader?.takeIf { it.isNotBlank() },
    item.formatLabel.takeIf { it.isNotBlank() },
    "Saved " + SimpleDateFormat("MMM d", locale).format(Date(item.addedAt)),
).joinToString(" · ")
