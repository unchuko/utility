package app.unchuko.music

import app.unchuko.data.entities.MediaKind
import app.unchuko.library.libraryItem
import app.unchuko.nav.Player
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.Test

class ShowVideoTest {
    @Test
    fun showVideoHiddenRules() {
        val video = libraryItem(1, "youtube.com", kind = MediaKind.Video)
        val audio = libraryItem(2, "youtube.com", kind = MediaKind.Audio)
        val hiddenVideo = libraryItem(3, "youtube.com", kind = MediaKind.Video, hidden = true)

        assertTrue(showVideoAvailable(video))
        assertFalse(showVideoAvailable(audio))
        assertTrue(showVideoAvailable(hiddenVideo))

        assertEquals(Player(1, audioOnly = false, fromHidden = false), showVideoRoute(video))
        assertEquals(Player(3, audioOnly = false, fromHidden = true), showVideoRoute(hiddenVideo))
    }
}
