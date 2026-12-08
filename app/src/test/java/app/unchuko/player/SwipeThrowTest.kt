package app.unchuko.player

import android.app.Application
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class SwipeThrowTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun throwGoesOffTheBottomAtTheFingersSpeed() {
        assertEquals(SwipeThrow(targetPx = 2000f, initialVelocityPxPerSec = 6000f), swipeThrow(2000f, 6000f))
        // A slow release, or one easing back up, starts from rest instead of moving up first.
        assertEquals(SwipeThrow(targetPx = 2000f, initialVelocityPxPerSec = 0f), swipeThrow(2000f, -300f))
    }

    private val offset = Animatable(0f)
    private var heightPx = 0
    private var offsetWhenLeft: Float? = null

    /** A full-screen swipe area that minimizes on a counted downward swipe, like the video screen. */
    private fun setContent() {
        compose.setContent {
            val scope = rememberCoroutineScope()
            Box(
                Modifier.fillMaxSize().testTag("area").onSizeChanged { heightPx = it.height }.verticalSwipes(
                    enabled = true,
                    offset = offset,
                    scope = scope,
                    canClaim = { _, _ -> true },
                    onRelease = { drag, velocity, height ->
                        if (swipeGesture(drag, height, velocity, density = density) == SwipeGesture.Down) {
                            { offsetWhenLeft = offset.value }
                        } else {
                            null
                        }
                    },
                ),
            )
        }
    }

    private val density get() = compose.density.density

    @Test
    fun aQuickFlickDownKeepsGoingOffTheBottomBeforeLeaving() {
        setContent()
        compose.mainClock.autoAdvance = false
        // Short (well under a quarter of the screen) and fast: counts only as a fling, as in the stalled case.
        compose.onNodeWithTag("area").performTouchInput {
            swipeDown(startY = height * 0.2f, endY = height * 0.32f, durationMillis = 40)
        }
        // Frame by frame: the throw must stop at the bottom, never overshoot past it (the spring is bounded).
        var max = offset.value
        repeat(60) {
            compose.mainClock.advanceTimeByFrame()
            max = maxOf(max, offset.value)
        }

        val left = assertNotNull(offsetWhenLeft, "the flick minimized")
        // The hand-off ran only once the screen was thrown to the bottom, not at the release point.
        assertEquals(heightPx.toFloat(), left, absoluteTolerance = 0.5f)
        assertEquals(heightPx.toFloat(), offset.value, absoluteTolerance = 0.5f)
        assertTrue(max <= heightPx + 0.5f, "max offset $max past the bottom $heightPx")
    }

    @Test
    fun aShortSlowDragSpringsBack() {
        setContent()
        compose.onNodeWithTag("area").performTouchInput {
            swipeDown(startY = height * 0.2f, endY = height * 0.3f, durationMillis = 2_000)
        }
        compose.waitForIdle()

        assertNull(offsetWhenLeft)
        assertEquals(0f, offset.value, absoluteTolerance = 0.5f)
    }
}
