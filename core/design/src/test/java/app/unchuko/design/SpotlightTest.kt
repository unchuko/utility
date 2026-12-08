package app.unchuko.design

import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.unchuko.design.components.SpotlightHost
import app.unchuko.design.components.SpotlightState
import app.unchuko.design.components.SpotlightStep
import app.unchuko.design.components.rememberSpotlightState
import app.unchuko.design.components.spotlightAnimationMillis
import app.unchuko.design.components.spotlightBubbleOffset
import app.unchuko.design.components.spotlightTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SpotlightTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val first = SpotlightStep("a", "Paste or share a link here.")
    private val second = SpotlightStep("b", "Your downloads live here.")

    private var finished: Boolean? = null
    private var underClicks = 0

    /** Two targets: "a" top-start, "b" placed at [bTopDp]; [registerB] = false leaves "b" unregistered. */
    private fun show(steps: List<SpotlightStep>, registerB: Boolean = true, bTopDp: Int = 200) {
        compose.setContent {
            UnchukoTheme {
                val state = rememberSpotlightState(steps)
                SpotlightHost(state = state, onFinished = { finished = it }) {
                    Box(Modifier.fillMaxSize()) {
                        Box(
                            Modifier
                                .offset(x = 40.dp, y = 60.dp)
                                .size(100.dp, 40.dp)
                                .testTag("targetA")
                                .clickable { underClicks++ }
                                .spotlightTarget("a")
                        )
                        if (registerB) {
                            Box(
                                Modifier
                                    .align(Alignment.TopStart)
                                    .offset(x = 40.dp, y = bTopDp.dp)
                                    .size(100.dp, 40.dp)
                                    .testTag("targetB")
                                    .spotlightTarget("b")
                            )
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    @Test
    fun highlightsRegisteredTarget() {
        show(listOf(first, second))
        compose.onNodeWithText(first.text).assertIsDisplayed()
        val target = compose.onNodeWithTag("targetA").getBoundsInRoot()
        val cutout = compose.onNodeWithTag("spotlight_cutout").getBoundsInRoot()
        assertEquals(target.left - 8.dp, cutout.left)
        assertEquals(target.top - 8.dp, cutout.top)
        assertEquals(target.right + 8.dp, cutout.right)
        assertEquals(target.bottom + 8.dp, cutout.bottom)
        // Room below: bubble sits under the target.
        val bubble = compose.onNodeWithTag("spotlight_bubble").getBoundsInRoot()
        assertTrue(bubble.top >= cutout.bottom)
    }

    @Test
    fun nextAdvancesAndDoneFinishes() {
        show(listOf(first, second))
        compose.onNodeWithText("Next").performClick()
        compose.waitForIdle()
        compose.onNodeWithText(second.text).assertIsDisplayed()
        assertNull(finished)
        compose.onNodeWithText("Done").performClick()
        compose.waitForIdle()
        assertEquals(false, finished)
        compose.onNodeWithTag("spotlight_bubble").assertDoesNotExist()
    }

    @Test
    fun skipFinishesSkipped() {
        show(listOf(first, second))
        compose.onNodeWithText("Skip").performClick()
        compose.waitForIdle()
        assertEquals(true, finished)
        compose.onNodeWithTag("spotlight_bubble").assertDoesNotExist()
    }

    /** A target that was laid out and briefly loses its bounds keeps its step; one gone past the grace is passed. */
    @Test
    fun seenTargetGetsGraceBeforePassOver() {
        val showA = mutableStateOf(true)
        compose.mainClock.autoAdvance = false
        compose.setContent {
            UnchukoTheme {
                val s = rememberSpotlightState(listOf(first, second))
                SpotlightHost(state = s, onFinished = { finished = it }) {
                    Box(Modifier.fillMaxSize()) {
                        if (showA.value) Box(Modifier.offset(40.dp, 60.dp).size(100.dp, 40.dp).spotlightTarget("a"))
                        Box(Modifier.offset(40.dp, 200.dp).size(100.dp, 40.dp).spotlightTarget("b"))
                    }
                }
            }
        }
        compose.mainClock.advanceTimeBy(100)
        compose.onNodeWithText(first.text).assertIsDisplayed()

        showA.value = false
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(200)
        showA.value = true
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(1000)
        compose.onNodeWithText(first.text).assertIsDisplayed()

        showA.value = false
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(1000)
        compose.onNodeWithText(second.text).assertIsDisplayed()
        assertNull(finished)
    }

    @Test
    fun stepWithoutBoundsIsSkipped() {
        // "b" missing in the middle: a -> (b skipped) -> a2.
        val third = SpotlightStep("a", "Track progress and failures here.")
        show(listOf(first, second, third), registerB = false)
        compose.onNodeWithText("Next").performClick()
        compose.waitForIdle()
        compose.onNodeWithText(second.text).assertDoesNotExist()
        compose.onNodeWithText(third.text).assertIsDisplayed()
        assertNull(finished)
    }

    @Test
    fun lastStepWithoutBoundsFinishes() {
        show(listOf(first, second), registerB = false)
        compose.onNodeWithText("Next").performClick()
        compose.waitForIdle()
        assertEquals(false, finished)
        compose.onNodeWithTag("spotlight_bubble").assertDoesNotExist()
    }

    @Test
    fun scrimSwallowsTaps() {
        show(listOf(first, second))
        compose.onNodeWithTag("targetA").performTouchInput { click(center) }
        compose.onNodeWithTag("targetA").performTouchInput { click(topLeft) }
        compose.waitForIdle()
        assertEquals(0, underClicks)
        assertNull(finished)
        compose.onNodeWithText(first.text).assertIsDisplayed()
    }

    @Test
    fun backSkips() {
        show(listOf(first, second))
        compose.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
        assertEquals(true, finished)
    }

    @Test
    fun bubbleAboveWhenNoRoomBelow() {
        val rootHeight = compose.activity.window.decorView.height
        val density = compose.activity.resources.displayMetrics.density
        val nearBottom = (rootHeight / density).toInt() - 120
        show(listOf(second), bTopDp = nearBottom)
        val cutout = compose.onNodeWithTag("spotlight_cutout").getBoundsInRoot()
        val bubble = compose.onNodeWithTag("spotlight_bubble").getBoundsInRoot()
        assertTrue("bubble ${bubble.bottom} should end above cut-out ${cutout.top}", bubble.bottom <= cutout.top)
    }

    @Test
    fun bubbleOffsetPlacementAndClamping() {
        val container = IntSize(1000, 2000)
        val bubble = IntSize(600, 300)
        // Below, centred, clamped to the 16px margin at the start edge.
        assertEquals(
            IntOffset(16, 150),
            spotlightBubbleOffset(Rect(0f, 50f, 100f, 130f), bubble, container, gapPx = 20, marginPx = 16),
        )
        // No room below: above the target; clamped at the end edge.
        assertEquals(
            IntOffset(384, 1500 - 20 - 300),
            spotlightBubbleOffset(Rect(900f, 1500f, 1000f, 1900f), bubble, container, gapPx = 20, marginPx = 16),
        )
    }

    @Test
    fun instantWhenAnimationsOff() {
        val resolver = compose.activity.contentResolver
        Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        assertEquals(0, spotlightAnimationMillis(compose.activity))
        Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        assertEquals(200, spotlightAnimationMillis(compose.activity))
        Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)

        // Clock paused: only a few frames pass, so a 200 ms enter couldn't complete.
        compose.mainClock.autoAdvance = false
        compose.setContent {
            UnchukoTheme {
                val s = rememberSpotlightState(listOf(first, second))
                SpotlightHost(state = s, onFinished = { finished = it }) {
                    Box(Modifier.fillMaxSize()) {
                        Box(Modifier.offset(40.dp, 60.dp).size(100.dp, 40.dp).spotlightTarget("a"))
                        Box(Modifier.offset(40.dp, 200.dp).size(100.dp, 40.dp).spotlightTarget("b"))
                    }
                }
            }
        }
        repeat(3) { compose.mainClock.advanceTimeByFrame() }
        compose.onNodeWithText(first.text).assertIsDisplayed()
        compose.onNodeWithText("Next").performClick()
        compose.waitForIdle() // drains the main looper (snapshot apply) without advancing the paused clock
        repeat(3) { compose.mainClock.advanceTimeByFrame() }
        compose.onNodeWithText(first.text).assertDoesNotExist()
        compose.onNodeWithText(second.text).assertIsDisplayed()
        assertFalse(finished == true)
    }
}
