package app.unchuko.music

import android.graphics.Bitmap
import androidx.compose.ui.graphics.Color
import androidx.palette.graphics.Palette

/** Now Playing gradient from artwork (Figma `07 Now Playing · Tint from artwork`). */
object ArtworkTint {
    /** Near-black bottom stop. */
    val FLOOR = Color(0xFF1E1030)

    /** Used when there is no artwork or tinting is off. */
    val FALLBACK = listOf(Color(0xFFC2410C), Color(0xFF9D174D), FLOOR)

    /** Three stops: vibrant ?: dominant, darkVibrant ?: darkMuted, then the 1E1030 floor. */
    fun from(bitmap: Bitmap): List<Color> {
        val palette = Palette.from(bitmap).maximumColorCount(16).generate()
        val top = palette.vibrantSwatch ?: palette.dominantSwatch
        val mid = palette.darkVibrantSwatch ?: palette.darkMutedSwatch
        return listOf(
            top?.let { Color(it.rgb) } ?: FALLBACK[0],
            mid?.let { Color(it.rgb) } ?: FALLBACK[1],
            FLOOR,
        )
    }
}
