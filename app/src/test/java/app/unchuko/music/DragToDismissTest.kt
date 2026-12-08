package app.unchuko.music

import android.app.Application
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class DragToDismissTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun thresholdIsInDpNotPixels() {
        // The old rule was a raw 160 px: about 53 dp on a 3x phone. Now the same dp distance decides on any density.
        assertFalse(nowPlayingDismisses(dragPx = 160f, velocityPxPerSec = 0f, density = 3f))
        assertTrue(nowPlayingDismisses(dragPx = 81f, velocityPxPerSec = 0f, density = 1f))
        assertTrue(nowPlayingDismisses(dragPx = 81f * 3f, velocityPxPerSec = 0f, density = 3f))
        assertFalse(nowPlayingDismisses(dragPx = 79f * 3f, velocityPxPerSec = 0f, density = 3f))
    }

    @Test
    fun flingsCountAndFlingingBackCancels() {
        assertTrue(nowPlayingDismisses(dragPx = 20f, velocityPxPerSec = 1_500f, density = 1f))
        assertFalse(nowPlayingDismisses(dragPx = 200f, velocityPxPerSec = -1_500f, density = 1f))
        assertFalse(nowPlayingDismisses(dragPx = 0f, velocityPxPerSec = 5_000f, density = 1f))
    }

    private var dismissed = 0
    private lateinit var offset: Animatable<Float, AnimationVector1D>

    private fun show(reduced: Boolean) = compose.setContent {
        val o = remember { Animatable(0f) }.also { offset = it }
        Box(
            Modifier.fillMaxSize().testTag("screen")
                .dragToDismiss(o, rememberCoroutineScope(), reduced, onDismiss = { dismissed++ }),
        )
    }

    @Test
    fun swipeDownThrowsTheScreenOffThenClosesOnce() {
        show(reduced = false)
        compose.onNodeWithTag("screen").performTouchInput { swipeDown(startY = top + 10f, endY = bottom * 0.6f) }
        compose.waitForIdle()
        assertEquals(1, dismissed)
        assertTrue(offset.value > 0f) // thrown down, not snapped back
    }

    @Test
    fun shortDragSettlesBack() {
        show(reduced = false)
        compose.onNodeWithTag("screen").performTouchInput { swipeDown(startY = top + 10f, endY = top + 40f, durationMillis = 800) }
        compose.waitForIdle()
        assertEquals(0, dismissed)
        assertEquals(0f, offset.value)
    }

    @Test
    fun reducedMotionClosesWithoutThrowing() {
        show(reduced = true)
        compose.mainClock.autoAdvance = false
        compose.onNodeWithTag("screen").performTouchInput { swipeDown(startY = top + 10f, endY = bottom * 0.6f) }
        assertEquals(1, dismissed)
    }
}
