package app.unchuko.player

import android.app.Application
import android.util.Rational
import androidx.media3.common.C
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class VideoLogicTest {

    @Test
    fun nextSpeedCycles() {
        // Test cycling through SPEEDS starting from 1f
        assertEquals(1.25f, nextSpeed(1f))
        assertEquals(1.5f, nextSpeed(1.25f))
        assertEquals(2f, nextSpeed(1.5f))
        assertEquals(0.5f, nextSpeed(2f))
        assertEquals(0.75f, nextSpeed(0.5f))
        assertEquals(1f, nextSpeed(0.75f)) // wraps to beginning

        // Test unknown value returns 1f
        assertEquals(1f, nextSpeed(3f))
        assertEquals(1f, nextSpeed(0.9f))
    }

    @Test
    fun seekTargetClamps() {
        // Seek backward clamped at 0
        assertEquals(0, seekTarget(5_000, -10_000, 60_000))

        // Seek forward clamped at duration
        assertEquals(60_000, seekTarget(55_000, 10_000, 60_000))

        // Seek with unknown duration (C.TIME_UNSET) only clamps at 0
        assertEquals(15_000, seekTarget(5_000, 10_000, C.TIME_UNSET))

        // Normal seek within bounds
        assertEquals(15_000, seekTarget(5_000, 10_000, 60_000))

        // Seek with zero or negative duration only clamps at 0
        assertEquals(15_000, seekTarget(5_000, 10_000, 0))
        assertEquals(15_000, seekTarget(5_000, 10_000, -1))
    }

    @Test
    fun nextSubtitleCycles() {
        val options = listOf("en", "hi")

        // null (off) → first
        assertEquals("en", nextSubtitle(options, null))

        // first → second
        assertEquals("hi", nextSubtitle(options, "en"))

        // last → null (off)
        assertNull(nextSubtitle(options, "hi"))

        // Single option
        assertEquals("en", nextSubtitle(listOf("en"), null))
        assertNull(nextSubtitle(listOf("en"), "en"))
    }

    @Test
    fun nextSubtitleEmpty() {
        // Empty list always returns null
        assertNull(nextSubtitle(emptyList(), null))
        assertNull(nextSubtitle(emptyList(), "en"))
    }

    @Test
    fun pipAspectClamps() {
        // Normal aspect ratio: 1920×1080 → 16:9
        assertEquals(Rational(16, 9), pipAspect(1920, 1080))

        // Zero dimensions → 16:9
        assertEquals(Rational(16, 9), pipAspect(0, 0))
        assertEquals(Rational(16, 9), pipAspect(0, 1080))
        assertEquals(Rational(16, 9), pipAspect(1920, 0))

        // Wide aspect clamped to 239:100
        assertEquals(Rational(239, 100), pipAspect(2390, 100))
        assertEquals(Rational(239, 100), pipAspect(3000, 100))

        // Tall aspect clamped to 100:239
        assertEquals(Rational(100, 239), pipAspect(100, 2390))
        assertEquals(Rational(100, 239), pipAspect(100, 3000))

        // Within range
        assertEquals(Rational(16, 9), pipAspect(1600, 900))
        assertEquals(Rational(4, 3), pipAspect(400, 300))
    }

    @Test
    fun speedLabels() {
        assertEquals("1.0×", speedLabel(1f))
        assertEquals("1.25×", speedLabel(1.25f))
        assertEquals("1.5×", speedLabel(1.5f))
        assertEquals("2.0×", speedLabel(2f))
        assertEquals("0.5×", speedLabel(0.5f))
        assertEquals("0.75×", speedLabel(0.75f))

        // Other values
        assertEquals("3.0×", speedLabel(3f))
        assertEquals("0.9×", speedLabel(0.9f))
    }
}
