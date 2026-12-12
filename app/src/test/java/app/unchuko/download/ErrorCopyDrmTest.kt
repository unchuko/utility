package app.unchuko.download

import app.unchuko.engine.DownloadErrorKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class ErrorCopyDrmTest {
    private val k = DownloadErrorKind.DrmProtected

    @Test
    fun musicServiceCopy() {
        assertEquals("Spotify is DRM-protected", ErrorCopy.sheetTitle(k, "Spotify", "open.spotify.com"))
        assertEquals("Its songs can't be downloaded.", ErrorCopy.sheetBody(k, "open.spotify.com"))
        assertEquals("Amazon Music is DRM-protected", ErrorCopy.sheetTitle(k, "Amazon Music", "music.amazon.in"))
    }

    @Test
    fun videoServiceCopy() {
        assertEquals("Netflix is DRM-protected", ErrorCopy.sheetTitle(k, "Netflix", "netflix.com"))
        assertEquals("Its videos can't be downloaded.", ErrorCopy.sheetBody(k, "netflix.com"))
    }

    @Test
    fun drmTitleOnAnOrdinarySiteDoesNotBlameTheSite() {
        assertEquals("This is DRM-protected", ErrorCopy.sheetTitle(k, "YouTube", "youtube.com"))
        assertEquals("DRM-protected media can't be downloaded.", ErrorCopy.sheetBody(k, "youtube.com"))
        assertEquals("This is DRM-protected", ErrorCopy.sheetTitle(k, "This site", null))
    }

    @Test
    fun noRetryCloseOnly() {
        assertFalse(ErrorCopy.canRetry(k))
        assertEquals("Close", ErrorCopy.sheetPrimary(k, "Spotify"))
        assertEquals(null, ErrorCopy.button(k, "Spotify"))
        assertEquals("DRM-protected — can't be downloaded", ErrorCopy.statusLine(k, "Spotify"))
        assertEquals("DRM-protected — can't be downloaded", ErrorCopy.finalStatusLine(k, "Spotify"))
    }

    @Test
    fun primeVideoOnAmazonGetsItsOwnCopy() {
        // amazon.<tld>/gp/video: the key is "amazon.com", the sheet's name is "Prime Video".
        assertEquals("Prime Video is DRM-protected", ErrorCopy.sheetTitle(k, "Prime Video", "amazon.com"))
        assertEquals("Its videos can't be downloaded.", ErrorCopy.sheetBody(k, "amazon.com", "Prime Video"))
    }
}
