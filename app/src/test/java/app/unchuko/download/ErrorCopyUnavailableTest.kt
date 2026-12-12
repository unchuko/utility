package app.unchuko.download

import app.unchuko.engine.DownloadErrorKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A removed / taken-down item: say so plainly, and don't offer a Retry that can't work. */
class ErrorCopyUnavailableTest {
    @Test
    fun unavailableCopy() {
        val k = DownloadErrorKind.Unavailable
        assertEquals("Not available on YouTube", ErrorCopy.statusLine(k, "YouTube"))
        assertEquals("Not available on YouTube", ErrorCopy.finalStatusLine(k, "YouTube"))
        assertEquals("Not available on YouTube", ErrorCopy.sheetTitle(k, "YouTube"))
        assertEquals("This item was removed or blocked. Retrying won't help.", ErrorCopy.sheetBody(k, "music.youtube.com"))
        assertEquals("Close", ErrorCopy.sheetPrimary(k, "YouTube"))
        assertNull(ErrorCopy.button(k, "YouTube"))
    }

    @Test
    fun geoBlockedKeepsItsOwnCopyAndRetry() {
        val k = DownloadErrorKind.GeoBlocked
        assertEquals("Not available in your region", ErrorCopy.statusLine(k, "YouTube"))
        assertNull(ErrorCopy.sheetBody(k, "youtube.com"))
        assertTrue(ErrorCopy.canRetry(k))
    }

    @Test
    fun copyNeverGuessesACause() {
        val k = DownloadErrorKind.Unavailable
        listOfNotNull(ErrorCopy.statusLine(k, "YouTube"), ErrorCopy.sheetTitle(k, "YouTube"), ErrorCopy.sheetBody(k, null))
            .forEach {
                assertFalse(it, it.contains("government", ignoreCase = true))
                assertFalse(it, it.contains("VPN", ignoreCase = true))
            }
    }

    @Test
    fun onlyUnavailableAndDrmCannotRetry() {
        val final = setOf(DownloadErrorKind.Unavailable, DownloadErrorKind.DrmProtected)
        final.forEach { assertFalse(it.name, ErrorCopy.canRetry(it)) }
        (DownloadErrorKind.entries - final).forEach { assertTrue(it.name, ErrorCopy.canRetry(it)) }
        assertTrue(ErrorCopy.canRetry(null))
    }

    @Test
    fun finalNetworkFailureOpensDetails() {
        assertEquals("Connection lost — tap for details", ErrorCopy.finalStatusLine(DownloadErrorKind.Network, "YouTube"))
    }
}
