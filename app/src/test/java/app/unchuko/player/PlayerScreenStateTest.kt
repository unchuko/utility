package app.unchuko.player

import android.content.pm.ActivityInfo
import app.unchuko.player.PlayerEffect.AutoPipEligible
import app.unchuko.player.PlayerEffect.Close
import app.unchuko.player.PlayerEffect.HandOffToAudio
import app.unchuko.player.PlayerEffect.Minimize
import app.unchuko.player.PlayerEffect.Pause
import app.unchuko.player.PlayerEvent.AppStopped
import app.unchuko.player.PlayerEvent.AudioTile
import app.unchuko.player.PlayerEvent.Back
import app.unchuko.player.PlayerEvent.CloseButton
import app.unchuko.player.PlayerEvent.DeviceUpright
import app.unchuko.player.PlayerEvent.MinimizeButton
import app.unchuko.player.PlayerEvent.PipChanged
import app.unchuko.player.PlayerEvent.SwipeDown
import app.unchuko.player.PlayerEvent.SwipeUp
import app.unchuko.player.PlayerEvent.ToggleFullscreen
import app.unchuko.player.PlayerMode.Closing
import app.unchuko.player.PlayerMode.Fullscreen
import app.unchuko.player.PlayerMode.HandedOffToAudio
import app.unchuko.player.PlayerMode.Minimizing
import app.unchuko.player.PlayerMode.Normal
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.Test

class PlayerScreenStateTest {
    private val normal = PlayerScreenState(Normal())
    private val fullscreen = PlayerScreenState(Fullscreen)
    private val wide = PlayerContext(canMinimize = true)
    private val tall = PlayerContext(canMinimize = true, vertical = true)
    private val noMini = PlayerContext(canMinimize = false)
    private val rotated = PlayerContext(canMinimize = true, landscape = true, sideways = true)

    private fun Transition.assert(mode: PlayerMode, vararg effects: PlayerEffect) {
        assertEquals(mode, state.mode)
        assertEquals(effects.toList(), this.effects)
    }

    private fun PlayerScreenState.leaving(mode: (PlayerMode.Active) -> PlayerMode) = copy(mode = mode(Normal()))

    // --- Entering fullscreen ---

    @Test
    fun normalSwipeUpWideVideoLocksLandscapeAndHidesBars() {
        val t = reduce(normal, SwipeUp, wide)
        t.assert(Fullscreen)
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE, orientationFor(t.state, wide))
        assertTrue(barsHidden(t.state, wide))
        assertTrue(fullscreenUi(t.state, wide))
    }

    @Test
    fun normalSwipeUpVerticalVideoStaysPortraitAndHidesBars() {
        val t = reduce(normal, SwipeUp, tall)
        t.assert(Fullscreen)
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, orientationFor(t.state, tall))
        assertTrue(barsHidden(t.state, tall))
    }

    @Test
    fun normalToggleEntersFullscreenAndClearsPortraitHold() {
        reduce(PlayerScreenState(Normal(holdPortrait = true)), ToggleFullscreen, wide).assert(Fullscreen)
    }

    @Test
    fun normalSwipeUpWithoutMinimizeStillEntersFullscreen() {
        reduce(normal, SwipeUp, noMini).assert(Fullscreen)
    }

    @Test
    fun normalIsUnlockedWithBarsShown() {
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED, orientationFor(normal, wide))
        assertFalse(barsHidden(normal, wide))
        assertFalse(fullscreenUi(normal, wide))
    }

    @Test
    fun rotatedToLandscapeWithoutToggleHidesBarsWithoutLocking() {
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED, orientationFor(normal, rotated))
        assertTrue(barsHidden(normal, rotated))
        assertTrue(fullscreenUi(normal, rotated))
    }

    @Test
    fun pipCountsAsFullscreenLayout() {
        assertTrue(fullscreenUi(normal.copy(inPip = true), wide))
    }

    // --- Leaving fullscreen ---

    @Test
    fun fullscreenSwipeDownExitsAndHoldsPortraitForWideVideo() {
        val t = reduce(fullscreen, SwipeDown, wide)
        t.assert(Normal(holdPortrait = true))
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, orientationFor(t.state, wide))
        assertFalse(barsHidden(t.state, wide.copy(landscape = true)))
    }

    @Test
    fun fullscreenSwipeDownWithoutMinimizeStillExits() {
        reduce(fullscreen, SwipeDown, noMini).assert(Normal(holdPortrait = true))
    }

    @Test
    fun fullscreenExitVerticalVideoDoesNotHoldPortrait() {
        reduce(fullscreen, SwipeDown, tall).assert(Normal(holdPortrait = false))
    }

    @Test
    fun fullscreenBackExits() {
        reduce(fullscreen, Back, wide).assert(Normal(holdPortrait = true))
    }

    @Test
    fun fullscreenToggleExits() {
        reduce(fullscreen, ToggleFullscreen, wide).assert(Normal(holdPortrait = true))
    }

    @Test
    fun fullscreenSwipeUpDoesNothing() {
        reduce(fullscreen, SwipeUp, wide).assert(Fullscreen)
    }

    @Test
    fun rotatedSwipeDownBackAndToggleExitToPortraitHold() {
        reduce(normal, SwipeDown, rotated).assert(Normal(holdPortrait = true))
        reduce(normal, Back, rotated).assert(Normal(holdPortrait = true))
        reduce(normal, ToggleFullscreen, rotated).assert(Normal(holdPortrait = true))
        reduce(normal, SwipeUp, rotated).assert(Normal())
    }

    @Test
    fun deviceUprightReleasesThePortraitHold() {
        val held = PlayerScreenState(Normal(holdPortrait = true))
        val t = reduce(held, DeviceUpright, wide)
        t.assert(Normal(holdPortrait = false))
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED, orientationFor(t.state, wide))
        assertTrue(holdsPortrait(held))
        assertFalse(holdsPortrait(t.state))
    }

    @Test
    fun portraitHoldKeepsBarsShownEvenWhileSideways() {
        assertFalse(barsHidden(PlayerScreenState(Normal(holdPortrait = true)), rotated))
    }

    // --- Leaving the screen ---

    @Test
    fun normalSwipeDownBackOrMinimizeButtonMinimizesWithoutPause() {
        for (event in listOf(SwipeDown, Back, MinimizeButton)) {
            val t = reduce(normal, event, wide)
            t.assert(Minimizing(Normal()), AutoPipEligible(false), Minimize)
            assertFalse(pausesOnDispose(t.state), "$event")
            assertFalse(autoPipEligible(t.state, wide.copy(isPlaying = true)), "$event")
        }
    }

    @Test
    fun withoutMinimizeBackAndCloseButtonCloseAndPauseOnDispose() {
        for (event in listOf(Back, CloseButton)) {
            val t = reduce(normal, event, noMini)
            t.assert(Closing(Normal()), AutoPipEligible(false), Close)
            assertTrue(pausesOnDispose(t.state), "$event")
        }
    }

    @Test
    fun withoutMinimizeNormalSwipeDownDoesNothing() {
        reduce(normal, SwipeDown, noMini).assert(Normal())
    }

    @Test
    fun minimizeButtonInFullscreenLeavesAndKeepsTheWindowAsIsDuringTheExit() {
        val t = reduce(fullscreen, MinimizeButton, wide)
        t.assert(Minimizing(Fullscreen), AutoPipEligible(false), Minimize)
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE, orientationFor(t.state, wide))
        assertTrue(barsHidden(t.state, wide))
    }

    @Test
    fun backInPipLeavesEvenIfSideways() {
        reduce(normal.copy(inPip = true), Back, rotated).assert(Minimizing(Normal()), AutoPipEligible(false), Minimize)
    }

    @Test
    fun audioTileHandsOffWithoutPause() {
        val t = reduce(normal, AudioTile, wide)
        t.assert(HandedOffToAudio(Normal()), AutoPipEligible(false), HandOffToAudio)
        assertFalse(pausesOnDispose(t.state))
    }

    @Test
    fun normalAndFullscreenPauseOnDispose() {
        assertTrue(pausesOnDispose(normal))
        assertTrue(pausesOnDispose(fullscreen))
    }

    @Test
    fun leavingStatesIgnoreFurtherGesturesAndButtons() {
        val gestures = listOf(ToggleFullscreen, SwipeUp, SwipeDown, Back, MinimizeButton, CloseButton, AudioTile)
        val leaving = listOf<(PlayerMode.Active) -> PlayerMode>(::Minimizing, ::Closing, ::HandedOffToAudio)
        for (mode in leaving) {
            val state = normal.leaving(mode)
            for (event in gestures) reduce(state, event, wide).assert(state.mode)
            assertFalse(swipeClaimable(state, wide, downward = true))
            assertFalse(swipeClaimable(state, wide, downward = false))
        }
    }

    @Test
    fun deviceUprightWhileLeavingStillReleasesTheHold() {
        val state = PlayerScreenState(Minimizing(Normal(holdPortrait = true)))
        reduce(state, DeviceUpright, wide).assert(Minimizing(Normal(holdPortrait = false)))
    }

    // --- App lifecycle / PiP ---

    @Test
    fun appStoppedOutsidePipPauses() {
        reduce(normal, AppStopped(inPip = false), wide).assert(Normal(), Pause)
        reduce(fullscreen, AppStopped(inPip = false), wide).assert(Fullscreen, Pause)
        reduce(normal.leaving(::Minimizing), AppStopped(inPip = false), wide).assert(Minimizing(Normal()), Pause)
        reduce(normal.leaving(::Closing), AppStopped(inPip = false), wide).assert(Closing(Normal()), Pause)
    }

    @Test
    fun appStoppedInPipDoesNotPause() {
        reduce(normal, AppStopped(inPip = true), wide).assert(Normal())
    }

    @Test
    fun appStoppedAfterAudioHandoffDoesNotPause() {
        reduce(normal.leaving(::HandedOffToAudio), AppStopped(inPip = false), wide).assert(HandedOffToAudio(Normal()))
    }

    @Test
    fun pipOnRecordsPipWithoutPause() {
        val t = reduce(normal, PipChanged(inPip = true, appStarted = false), wide)
        t.assert(Normal())
        assertTrue(t.state.inPip)
    }

    @Test
    fun pipWindowDismissedWhileAppStoppedPauses() {
        val inPip = normal.copy(inPip = true)
        val t = reduce(inPip, PipChanged(inPip = false, appStarted = false), wide)
        t.assert(Normal(), Pause)
        assertFalse(t.state.inPip)
    }

    @Test
    fun pipExpandedBackToTheAppDoesNotPause() {
        reduce(normal.copy(inPip = true), PipChanged(inPip = false, appStarted = true), wide).assert(Normal())
    }

    @Test
    fun pipDismissedAfterAudioHandoffDoesNotPause() {
        val state = normal.leaving(::HandedOffToAudio).copy(inPip = true)
        reduce(state, PipChanged(inPip = false, appStarted = false), wide).assert(HandedOffToAudio(Normal()))
    }

    // --- Auto-PiP eligibility ---

    @Test
    fun autoPipOnlyWhilePlayingVideoOnTheScreen() {
        val playing = wide.copy(isPlaying = true)
        assertTrue(autoPipEligible(normal, playing))
        assertTrue(autoPipEligible(fullscreen, playing))
        assertFalse(autoPipEligible(normal, wide))
        assertFalse(autoPipEligible(normal, playing.copy(audioOnly = true)))
        // A screen on its way out (any exit) must not auto-enter PiP if Home is pressed during the animation.
        assertFalse(autoPipEligible(normal.leaving(::Minimizing), playing))
        assertFalse(autoPipEligible(normal.leaving(::Closing), playing))
        assertFalse(autoPipEligible(normal.leaving(::HandedOffToAudio), playing))
    }

    // --- Which swipes the screen claims ---

    @Test
    fun swipeClaimsFollowTheMode() {
        // Normal: up always (fullscreen), down only if it can minimize.
        assertTrue(swipeClaimable(normal, wide, downward = false))
        assertTrue(swipeClaimable(normal, wide, downward = true))
        assertTrue(swipeClaimable(normal, noMini, downward = false))
        assertFalse(swipeClaimable(normal, noMini, downward = true))
        // Fullscreen (⛶ or rotated): only down (exit).
        assertTrue(swipeClaimable(fullscreen, noMini, downward = true))
        assertFalse(swipeClaimable(fullscreen, wide, downward = false))
        assertFalse(swipeClaimable(normal, rotated, downward = false))
    }
}
