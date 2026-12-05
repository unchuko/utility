package app.unchuko.player

import app.unchuko.data.entities.MediaKind
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.Test

class PlayerRouteTest {
    @Test
    fun rerunAttachesToTheQueueThatMovedOn() {
        // Opened on V1, the queue now plays V3; recreation re-runs the route with V1.
        assertEquals(ReopenAction.Reattach, reopenAction(3, ended = false, itemId = 1, rerun = true, queueIds = listOf(1, 2, 3)))
        // The first open of a tapped video still plays it on its own, even if a queue holds it.
        assertEquals(ReopenAction.PlayVideo, reopenAction(3, ended = false, itemId = 1, rerun = false, queueIds = listOf(1, 2, 3)))
        // A queue that ended, or one that no longer holds the item, starts again.
        assertEquals(ReopenAction.PlayVideo, reopenAction(3, ended = true, itemId = 1, rerun = true, queueIds = listOf(1, 3)))
        assertEquals(ReopenAction.PlayVideo, reopenAction(3, ended = false, itemId = 1, rerun = true, queueIds = listOf(3)))
    }

    @Test
    fun videoScreenFollowsItsQueueToTheNextVideoOnly() {
        val a = app.unchuko.library.libraryItem(1, "youtube.com")
        val b = app.unchuko.library.libraryItem(2, "youtube.com")
        val song = app.unchuko.library.libraryItem(3, "youtube.com", kind = MediaKind.Audio)
        val other = app.unchuko.library.libraryItem(4, "youtube.com")

        assertEquals(a, videoShown(a, a, listOf(a, b)))
        assertEquals(b, videoShown(a, b, listOf(a, b))) // the queue advanced
        assertEquals(a, videoShown(a, null, listOf(a, b)))
        assertEquals(a, videoShown(a, song, listOf(a, song)))
        assertEquals(a, videoShown(a, other, listOf(other))) // a different queue
    }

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
    // What a counted swipe does per mode (minimize / fullscreen / exit) is covered in PlayerScreenStateTest.
    private fun act(drag: Float, velocity: Float) =
        swipeGesture(drag, heightPx = 2000f, velocityPxPerSec = velocity, density = 2.5f)

    @Test
    fun swipeDownPastQuarterOrFastFlingCounts() {
        assertEquals(SwipeGesture.Down, act(drag = 600f, velocity = 0f))
        assertEquals(SwipeGesture.Down, act(drag = 80f, velocity = 3000f))
    }

    @Test
    fun smallSlowSwipeDoesNothing() {
        assertEquals(SwipeGesture.None, act(drag = 200f, velocity = 500f))
        assertEquals(SwipeGesture.None, act(drag = -200f, velocity = -500f))
        assertEquals(SwipeGesture.None, act(drag = 0f, velocity = 0f))
    }

    @Test
    fun swipeFlungBackTheOtherWayDoesNothing() {
        assertEquals(SwipeGesture.None, act(drag = 600f, velocity = -3000f))
        assertEquals(SwipeGesture.None, act(drag = -600f, velocity = 3000f))
    }

    @Test
    fun swipeUpPastQuarterOrFastFlingCounts() {
        assertEquals(SwipeGesture.Up, act(drag = -600f, velocity = 0f))
        assertEquals(SwipeGesture.Up, act(drag = -80f, velocity = -3000f))
    }
}
