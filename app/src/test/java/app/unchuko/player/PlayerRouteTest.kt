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
}
