package app.unchuko.player

import android.app.Application
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.Lifecycle
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.width
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.VideoSize
import app.unchuko.data.entities.MediaKind
import app.unchuko.design.UnchukoTheme
import app.unchuko.library.FakeLibraryDao
import app.unchuko.library.libraryItem
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Pinch to zoom and hold for 2x on the video screen, through the real controller and a fake player. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class VideoPlayerGesturesTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val scope = TestScope(UnconfinedTestDispatcher())
    private val fake = FakePlayer().apply {
        durationMs = 600_000
        // 2.4:1, so Fit and Fill differ on any stage.
        fVideoSize = VideoSize(2400, 1000)
    }
    private val controller = PlayerController(FakeLibraryDao(), { it(FakeConnection(fake)) }, scope)
    private val clip = libraryItem(1, "youtube.com", kind = MediaKind.Video, title = "Clip")
    private val other = libraryItem(2, "youtube.com", kind = MediaKind.Video, title = "Other")
    private var item by mutableStateOf(clip)
    private var swipedAway = 0
    private val autoPip = AutoPip()

    @Before
    fun setUp() {
        startKoin {
            modules(
                module {
                    single { controller }
                    single { autoPip }
                },
            )
        }
        controller.playVideo(clip)
        idle()
        compose.setContent {
            UnchukoTheme(reducedMotion = true) {
                VideoPlayerScreen(
                    item = item,
                    onAudioOnly = {},
                    onClose = {},
                    canMinimize = true,
                    onSwipedAway = { swipedAway++ },
                )
            }
        }
        compose.waitForIdle()
    }

    @After
    fun tearDown() {
        stopKoin()
        scope.cancel()
        idle()
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun enterFullscreen() {
        compose.onNodeWithContentDescription("Full screen").performClick()
        compose.waitForIdle()
    }

    private fun frameWidth(): Dp = compose.onNodeWithTag(VIDEO_FRAME_TAG).getUnclippedBoundsInRoot().width
    private fun rootWidth(): Dp = compose.onRoot().getUnclippedBoundsInRoot().width

    private fun pinchOut() = compose.onRoot().performTouchInput {
        val y = height * 0.3f
        pinch(
            start0 = Offset(width * 0.42f, y), end0 = Offset(width * 0.1f, y),
            start1 = Offset(width * 0.58f, y), end1 = Offset(width * 0.9f, y),
        )
    }

    private fun pinchIn() = compose.onRoot().performTouchInput {
        val y = height * 0.3f
        pinch(
            start0 = Offset(width * 0.1f, y), end0 = Offset(width * 0.42f, y),
            start1 = Offset(width * 0.9f, y), end1 = Offset(width * 0.58f, y),
        )
    }

    private fun SemanticsNodeInteraction.holdAt(xFraction: Float, heldMs: Long, whileHeld: () -> Unit = {}) {
        performTouchInput { down(Offset(width * xFraction, height * 0.3f)) }
        compose.mainClock.advanceTimeBy(heldMs)
        whileHeld()
        performTouchInput { up() }
        compose.mainClock.advanceTimeBy(800)
    }

    // --- Pinch to zoom ---

    @Test
    fun pinchOutFillsAndPinchInFitsWithALabel() {
        enterFullscreen()
        assertTrue(frameWidth() <= rootWidth(), "starts fitted")

        pinchOut()
        compose.waitForIdle()
        assertTrue(frameWidth() > rootWidth(), "filled: the picture overflows the screen")
        compose.onNodeWithText("Zoomed to fill").assertExists()

        pinchIn()
        compose.waitForIdle()
        assertTrue(frameWidth() <= rootWidth(), "fitted again")
        compose.onNodeWithText("Original").assertExists()
    }

    @Test
    fun aSmallPinchSnapsBackToWhereItWas() {
        enterFullscreen()
        val fitted = frameWidth()
        compose.onRoot().performTouchInput {
            val y = height * 0.3f
            pinch(
                start0 = Offset(centerX - 100f, y), end0 = Offset(centerX - 104f, y),
                start1 = Offset(centerX + 100f, y), end1 = Offset(centerX + 104f, y),
            )
        }
        compose.waitForIdle()
        assertEquals(fitted, frameWidth())
        compose.onAllNodesWithText("Zoomed to fill").assertCountEquals(0)
    }

    @Test
    fun aPinchIsNeverASwipeOrATap() {
        // Portrait stage: no zoom there, but two fingers moving down still don't minimize.
        compose.onRoot().performTouchInput {
            pinch(
                start0 = Offset(width * 0.3f, width * 0.1f), end0 = Offset(width * 0.3f, width * 0.5f),
                start1 = Offset(width * 0.6f, width * 0.1f), end1 = Offset(width * 0.6f, width * 0.5f),
                durationMillis = 50, // a flick: one finger alone would minimize
            )
        }
        compose.mainClock.advanceTimeBy(1_000)
        assertEquals(0, swipedAway)
    }

    @Test
    fun zoomResetsForANewVideo() {
        enterFullscreen()
        pinchOut()
        compose.waitForIdle()
        assertTrue(frameWidth() > rootWidth())

        controller.playVideo(other)
        item = other
        idle()
        compose.waitForIdle()
        assertTrue(frameWidth() <= rootWidth(), "the new video starts fitted")
    }

    @Test
    fun talkBackCanZoomThroughACustomAction() {
        enterFullscreen()
        val video = compose.onNodeWithContentDescription("Video")
        val actions = video.fetchSemanticsNode().config[SemanticsActions.CustomActions]
        assertEquals(listOf("Zoom to fill"), actions.map { it.label })
        compose.runOnUiThread { actions.single().action() }
        compose.waitForIdle()
        assertTrue(frameWidth() > rootWidth())
        val after = compose.onNodeWithContentDescription("Video").fetchSemanticsNode().config[SemanticsActions.CustomActions]
        assertEquals(listOf("Original size"), after.map { it.label })
    }

    @Test
    fun holdAndPinchStillWorkAfterTheScreenMovesOnToTheNextItem() {
        // A queue moving on swaps the item in the same screen (PlayerRoute passes the shown item).
        controller.playVideo(other)
        item = other
        idle()
        compose.waitForIdle()
        enterFullscreen()

        pinchOut()
        compose.waitForIdle()
        assertTrue(frameWidth() > rootWidth(), "pinch zooms the new item")

        compose.mainClock.autoAdvance = false
        compose.onRoot().holdAt(0.9f, heldMs = 1_000) { assertEquals(2f, fake.params.speed) }
        assertEquals(1f, fake.params.speed)
    }

    @Test
    fun aHoldFromPausedIsNotEligibleForAutoPip() {
        controller.pause()
        idle()
        enterFullscreen()
        compose.mainClock.autoAdvance = false
        compose.onRoot().holdAt(0.9f, heldMs = 1_000) {
            assertTrue(fake.fPlayWhenReady)
            idle()
            compose.mainClock.advanceTimeBy(100)
            assertTrue(controller.nowPlaying.value?.isPlaying == true, "playing while held")
            assertFalse(autoPip.eligible.value, "Home mid-hold must not take a paused video into PiP")
        }
    }

    @Test
    fun leavingTheAppMidHoldRestoresSpeedAndPause() {
        controller.pause()
        idle()
        enterFullscreen()
        compose.mainClock.autoAdvance = false
        compose.onRoot().performTouchInput { down(Offset(width * 0.9f, height * 0.3f)) }
        compose.mainClock.advanceTimeBy(1_000)
        assertEquals(2f, fake.params.speed)

        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        idle()
        assertEquals(1f, fake.params.speed)
        assertFalse(fake.fPlayWhenReady)
    }

    // --- Hold for 2x ---

    @Test
    fun holdingTheRightSidePlaysAt2xAndReleaseRestoresTheSpeed() {
        enterFullscreen()
        compose.mainClock.autoAdvance = false
        compose.onRoot().holdAt(0.9f, heldMs = 1_000) {
            assertEquals(2f, fake.params.speed)
            compose.onNodeWithText("2x ▸▸").assertExists()
        }
        assertEquals(1f, fake.params.speed)
        compose.onAllNodesWithText("2x ▸▸").assertCountEquals(0)
    }

    @Test
    fun holdingTheLeftSideRestoresAPreviousCustomSpeed() {
        fake.update { params = PlaybackParameters(1.5f) }
        enterFullscreen()
        compose.mainClock.autoAdvance = false
        compose.onRoot().holdAt(0.1f, heldMs = 1_000) { assertEquals(2f, fake.params.speed) }
        assertEquals(1.5f, fake.params.speed)
        assertTrue(fake.fPlayWhenReady, "still playing")
    }

    @Test
    fun holdingWhilePausedPlaysThenPausesOnRelease() {
        controller.pause()
        idle()
        enterFullscreen()
        assertFalse(fake.fPlayWhenReady)
        compose.mainClock.autoAdvance = false
        compose.onRoot().holdAt(0.9f, heldMs = 1_000) {
            assertTrue(fake.fPlayWhenReady, "plays while held")
            assertEquals(2f, fake.params.speed)
        }
        assertFalse(fake.fPlayWhenReady, "paused again")
        assertEquals(1f, fake.params.speed)
    }

    @Test
    fun holdingTheMiddleDoesNothingNew() {
        enterFullscreen()
        compose.mainClock.autoAdvance = false
        compose.onRoot().holdAt(0.5f, heldMs = 1_000) {
            assertEquals(1f, fake.params.speed)
            compose.onAllNodesWithText("2x ▸▸").assertCountEquals(0)
        }
        assertEquals(1f, fake.params.speed)
    }

    @Test
    fun aHoldNeitherTogglesTheControlsNorSeeks() {
        enterFullscreen()
        val before = fake.positionMs
        compose.mainClock.autoAdvance = false
        compose.onRoot().holdAt(0.9f, heldMs = 1_000)
        compose.onNodeWithContentDescription("Minimize").assertExists()
        assertEquals(before, fake.positionMs)
    }

    @Test
    fun aDoubleTapOnTheRightStillSeeksForward() {
        enterFullscreen()
        val before = fake.positionMs
        compose.onRoot().performTouchInput { doubleClick(Offset(width * 0.9f, height * 0.3f)) }
        compose.waitForIdle()
        // The fake's clock runs while playing: a few ms on top of the 10 s step.
        assertTrue(fake.positionMs - before in SEEK_STEP_MS until SEEK_STEP_MS + 500)
        compose.onNodeWithText("+10 s").assertExists()
    }

    @Test
    fun aTapStillTogglesTheControls() {
        enterFullscreen()
        compose.mainClock.autoAdvance = false
        compose.onRoot().performTouchInput { click(Offset(width * 0.9f, height * 0.3f)) }
        compose.mainClock.advanceTimeBy(1_000)
        compose.onAllNodesWithContentDescription("Minimize").assertCountEquals(0)
    }

    @Test
    fun aSwipeDownStillMinimizes() {
        compose.mainClock.autoAdvance = false
        compose.onRoot().performTouchInput {
            swipeDown(startY = width * 0.2f, endY = width * 0.4f, durationMillis = 30)
        }
        compose.mainClock.advanceTimeBy(1_000)
        assertEquals(1, swipedAway)
    }
}
