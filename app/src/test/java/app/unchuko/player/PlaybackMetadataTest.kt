package app.unchuko.player

import android.app.Application
import app.unchuko.library.libraryItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class PlaybackMetadataTest {
    @Test
    fun hiddenItemMetadataIsGeneric() {
        val hidden = libraryItem(5, "youtube.com", title = "Private thing", hidden = true)
            .copy(uploader = "Someone", thumbnailUri = "https://i.ytimg.com/vi/x/hq.jpg")

        val meta = metadataFor(hidden)

        assertEquals("Unchuko", meta.title.toString())
        assertNull(meta.artist)
        assertNull(meta.artworkUri)
        assertNull(artworkFor(hidden)) // no remote artwork fetch (tint uses the fallback gradient)
    }

    @Test
    fun visibleItemMetadataUsesItem() {
        val item = libraryItem(6, "youtube.com", title = "Song").copy(uploader = "M83", thumbnailUri = "https://i.ytimg.com/a.jpg")
        val meta = metadataFor(item)
        assertEquals("Song", meta.title.toString())
        assertEquals("M83", meta.artist.toString())
        assertEquals("https://i.ytimg.com/a.jpg", meta.artworkUri.toString())
    }

    @Test
    fun miniBarTextHidesHiddenItems() {
        val hidden = libraryItem(7, "youtube.com", title = "Private thing", hidden = true).copy(uploader = "Someone")
        assertEquals("Unchuko" to null, miniBarText(hidden))
    }

    @Test
    fun miniBarTextUsesUploaderOrSite() {
        val item = libraryItem(8, "youtube.com", title = "Song").copy(uploader = "M83")
        assertEquals("Song" to "M83", miniBarText(item))
        assertEquals("Song" to "YouTube", miniBarText(item.copy(uploader = null)))
    }
}
