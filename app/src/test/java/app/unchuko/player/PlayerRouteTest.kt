package app.unchuko.player

import app.unchuko.data.entities.MediaKind
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.Test

class PlayerRouteTest {
    @Test
    fun reopenActionSameItemReattaches() {
        // Mini player tap, or "Show video" after Audio: same item still playing → reattach, no restart.
        assertEquals(ReopenAction.Reattach, reopenAction(nowPlayingId = 7, ended = false, itemId = 7))
    }

    @Test
    fun reopenActionEndedPlaysVideo() {
        assertEquals(ReopenAction.PlayVideo, reopenAction(nowPlayingId = 7, ended = true, itemId = 7))
    }

    @Test
    fun reopenActionOtherItemPlaysVideo() {
        assertEquals(ReopenAction.PlayVideo, reopenAction(nowPlayingId = 8, ended = false, itemId = 7))
    }

    @Test
    fun reopenActionNothingPlayingPlaysVideo() {
        assertEquals(ReopenAction.PlayVideo, reopenAction(nowPlayingId = null, ended = false, itemId = 7))
    }

    @Test
    fun miniPlayerShowsVideoOnlyForVideoWithPicture() {
        assertTrue(showsMiniVideo(MediaKind.Video, audioOnly = false))
        assertFalse(showsMiniVideo(MediaKind.Video, audioOnly = true))
        assertFalse(showsMiniVideo(MediaKind.Audio, audioOnly = false))
    }

    @Test
    fun canMinimizeOnlyBackToATabScreen() {
        // The mini player only shows on tab screens; elsewhere (e.g. Hidden items) minimize would play invisibly.
        assertTrue(canMinimize(previousRouteIsTab = true))
        assertFalse(canMinimize(previousRouteIsTab = false))
    }

    @Test
    fun pausesOnStopOnlyForAVideoPictureOffThePlayerAndNotInPip() {
        assertTrue(shouldPauseOnStop(hasVideoPicture = true, playerOnTop = false, inPip = false))
        // The video screen applies its own rule (Audio handoff aware) while it is on top.
        assertFalse(shouldPauseOnStop(hasVideoPicture = true, playerOnTop = true, inPip = false))
        assertFalse(shouldPauseOnStop(hasVideoPicture = true, playerOnTop = false, inPip = true))
        // Music / audio-only keeps playing in the background.
        assertFalse(shouldPauseOnStop(hasVideoPicture = false, playerOnTop = false, inPip = false))
    }

    // Screen 2000 px tall, density 2.5 (so 1000 dp/s = 2500 px/s; 25% = 500 px). Drag is signed, down > 0.
    private fun act(drag: Float, velocity: Float, fullscreen: Boolean = false, canMinimize: Boolean = true) =
        swipeAction(drag, heightPx = 2000f, velocityPxPerSec = velocity, density = 2.5f, fullscreen, canMinimize)

    @Test
    fun swipeDownPastQuarterOrFastFlingMinimizes() {
        assertEquals(SwipeAction.Minimize, act(drag = 600f, velocity = 0f))
        assertEquals(SwipeAction.Minimize, act(drag = 80f, velocity = 3000f))
    }

    @Test
    fun smallSlowSwipeDoesNothing() {
        assertEquals(SwipeAction.None, act(drag = 200f, velocity = 500f))
        assertEquals(SwipeAction.None, act(drag = -200f, velocity = -500f))
        assertEquals(SwipeAction.None, act(drag = 0f, velocity = 0f))
    }

    @Test
    fun swipeFlungBackTheOtherWayDoesNothing() {
        assertEquals(SwipeAction.None, act(drag = 600f, velocity = -3000f))
        assertEquals(SwipeAction.None, act(drag = -600f, velocity = 3000f))
    }

    @Test
    fun swipeDownWithoutMinimizeDoesNothing() {
        assertEquals(SwipeAction.None, act(drag = 600f, velocity = 3000f, canMinimize = false))
    }

    @Test
    fun swipeUpEntersFullscreen() {
        assertEquals(SwipeAction.EnterFullscreen, act(drag = -600f, velocity = 0f))
        assertEquals(SwipeAction.EnterFullscreen, act(drag = -80f, velocity = -3000f))
        assertEquals(SwipeAction.EnterFullscreen, act(drag = -600f, velocity = 0f, canMinimize = false))
    }

    @Test
    fun inFullscreenSwipeDownExitsAndSwipeUpDoesNothing() {
        assertEquals(SwipeAction.ExitFullscreen, act(drag = 600f, velocity = 0f, fullscreen = true))
        assertEquals(SwipeAction.ExitFullscreen, act(drag = 80f, velocity = 3000f, fullscreen = true, canMinimize = false))
        assertEquals(SwipeAction.None, act(drag = -600f, velocity = -3000f, fullscreen = true))
    }
}
