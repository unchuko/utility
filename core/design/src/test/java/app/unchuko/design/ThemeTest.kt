package app.unchuko.design

import android.graphics.Color as AndroidColor
import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ThemeTest {
    @Test
    fun lightAndDarkMatchFigma() {
        val l = unchukoColors(ResolvedMode.Light, Accent.Preset(AccentPreset.Iris), false)
        assertEquals(Color(0xFFF2F2F7), l.bg)
        assertEquals(Color(0xFF5856D6), l.accent)
        val d = unchukoColors(ResolvedMode.Dark, Accent.Preset(AccentPreset.Iris), false)
        assertEquals(Color(0xFF1C1C1E), d.surface)
        assertEquals(Color(0xFF7D7AFF), d.accent)
        assertEquals(
            Color(0xFF0D0D0F),
            unchukoColors(ResolvedMode.PureBlack, Accent.Preset(AccentPreset.Iris), false).surface
        )
    }

    @Test
    fun contrastOfBlackOnWhiteIs21() =
        assertEquals(21.0, contrastRatio(Color.Black, Color.White), 0.01)

    @Test
    fun onAccentAlwaysReadable() {
        val accents = AccentPreset.entries.map { Accent.Preset(it) } +
                (0 until 360 step 15).map { Accent.Custom(hsvToArgb(it.toFloat(), 0.8f, 0.9f)) }
        for (m in ResolvedMode.entries) for (a in accents) {
            val c = unchukoColors(m, a, false)
            assertTrue("$m $a", contrastRatio(c.onAccent, c.accent) >= 4.5)
            assertTrue("$m $a vs surface", contrastRatio(c.accent, c.surface) >= 3.0)
        }
    }

    @Test
    fun orangeGetsDarkText() = assertEquals(
        Color(0xFF0B0B0F),
        unchukoColors(ResolvedMode.Light, Accent.Preset(AccentPreset.Orange), false).onAccent
    )
}

/**
 * Test helper to convert HSV to ARGB Long for custom accent testing.
 */
private fun hsvToArgb(hue: Float, saturation: Float, value: Float): Long {
    val rgb = AndroidColor.HSVToColor(floatArrayOf(hue, saturation, value))
    return (0xFFL shl 32) or (rgb.toLong() and 0xFFFFFFFFL)
}
