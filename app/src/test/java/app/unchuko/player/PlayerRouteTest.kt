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

    // Screen 2000 px tall, density 2.5 (so 1000 dp/s = 2500 px/s).
    @Test
    fun swipeReleasePastQuarterOfTheScreenMinimizes() {
        assertTrue(shouldMinimizeOnRelease(dragPx = 600f, heightPx = 2000f, velocityPxPerSec = 0f, density = 2.5f))
    }

    @Test
    fun fastDownwardFlingMinimizes() {
        assertTrue(shouldMinimizeOnRelease(dragPx = 80f, heightPx = 2000f, velocityPxPerSec = 3000f, density = 2.5f))
    }

    @Test
    fun smallSlowDragSnapsBack() {
        assertFalse(shouldMinimizeOnRelease(dragPx = 200f, heightPx = 2000f, velocityPxPerSec = 500f, density = 2.5f))
    }

    @Test
    fun upwardDragOrFlingSnapsBack() {
        assertFalse(shouldMinimizeOnRelease(dragPx = 0f, heightPx = 2000f, velocityPxPerSec = -4000f, density = 2.5f))
        // Dragged far down, then flung back up: the upward fling cancels.
        assertFalse(shouldMinimizeOnRelease(dragPx = 600f, heightPx = 2000f, velocityPxPerSec = -3000f, density = 2.5f))
    }
}
