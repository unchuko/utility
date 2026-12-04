package app.unchuko.player

import android.app.Application
import android.util.Rational
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class AutoPipTest {

    @Test
    fun autoPipRules() {
        assertTrue(autoPipEligible(onVideoScreen = true, isPlaying = true, audioOnly = false))
        for (onScreen in listOf(true, false)) for (playing in listOf(true, false)) for (audio in listOf(true, false)) {
            if (onScreen && playing && !audio) continue
            assertFalse("($onScreen,$playing,$audio)", autoPipEligible(onScreen, playing, audio))
        }
    }

    @Test
    fun updateStoresAspect() {
        val pip = AutoPip()
        assertFalse(pip.eligible.value)
        pip.update(true, Rational(4, 3))
        assertTrue(pip.eligible.value)
        assertEquals(Rational(4, 3), pip.aspect)
        pip.update(false, Rational(21, 9))
        assertFalse(pip.eligible.value)
        assertEquals(Rational(21, 9), pip.aspect)
    }

    @Test
    fun onlyTheCurrentScreenOwnsAutoPip() {
        val pip = AutoPip()
        val old = Any()
        val new = Any()
        pip.claim(old)
        pip.update(true, Rational(16, 9), old)
        pip.claim(new) // a second video screen composes while the old one is still fading out
        pip.update(true, Rational(9, 16), new)

        pip.update(false, Rational(4, 3), old) // the old screen's late update is ignored
        assertTrue(pip.eligible.value)
        assertEquals(Rational(9, 16), pip.aspect)

        assertFalse(pip.release(old)) // disposing the old screen resets nothing
        assertTrue(pip.eligible.value)

        assertTrue(pip.release(new))
        assertFalse(pip.eligible.value)
        assertFalse(pip.release(new))
    }
}
