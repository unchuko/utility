package app.unchuko.player

import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.Test

class PlayerRouteTest {
    @Test
    fun reattachesOnlyForTheSameItemPlayingAudioOnly() {
        // "Show video" handoff: same item, audio-only → re-enable the picture, no restart.
        assertTrue(shouldReattach(nowPlayingId = 7, audioOnly = true, itemId = 7))
        // Same item but the video was left (paused/ended with picture on) → playVideo resumes it.
        assertFalse(shouldReattach(nowPlayingId = 7, audioOnly = false, itemId = 7))
        // Another item, or nothing playing → playVideo.
        assertFalse(shouldReattach(nowPlayingId = 8, audioOnly = true, itemId = 7))
        assertFalse(shouldReattach(nowPlayingId = null, audioOnly = true, itemId = 7))
    }
}
