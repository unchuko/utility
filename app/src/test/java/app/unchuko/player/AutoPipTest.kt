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
}
