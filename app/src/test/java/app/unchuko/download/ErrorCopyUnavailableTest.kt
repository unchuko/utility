package app.unchuko.download

import app.unchuko.engine.DownloadErrorKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A removed / region-blocked / private track: say so plainly, and don't offer a Retry that can't work. */
class ErrorCopyUnavailableTest {
    @Test
    fun unavailableCopy() {
        val k = DownloadErrorKind.Unavailable
        assertEquals("Not available on YouTube", ErrorCopy.statusLine(k, "YouTube"))
        assertEquals("Not available on YouTube", ErrorCopy.finalStatusLine(k, "YouTube"))
        assertEquals("Not available on YouTube", ErrorCopy.sheetTitle(k, "YouTube"))
        assertEquals(
            "This track was removed or is blocked in your region. Retrying won't help.",
            ErrorCopy.sheetBody(k, "music.youtube.com"),
        )
        assertEquals("Close", ErrorCopy.sheetPrimary(k, "YouTube"))
        assertNull(ErrorCopy.button(k, "YouTube"))
    }

    @Test
    fun privateCopy() {
        val k = DownloadErrorKind.Private
        assertEquals("This video is private.", ErrorCopy.statusLine(k, "YouTube"))
        assertEquals("Not available on YouTube", ErrorCopy.sheetTitle(k, "YouTube"))
        assertEquals("This video is private.", ErrorCopy.sheetBody(k, "youtube.com"))
        assertEquals("Close", ErrorCopy.sheetPrimary(k, "YouTube"))
    }

    @Test
    fun copyNeverGuessesACause() {
        val all = listOf(DownloadErrorKind.Unavailable, DownloadErrorKind.Private).flatMap {
            listOfNotNull(ErrorCopy.statusLine(it, "YouTube"), ErrorCopy.sheetTitle(it, "YouTube"), ErrorCopy.sheetBody(it, null))
        }
        all.forEach { assertFalse(it, it.contains("government", ignoreCase = true)) }
    }

    @Test
    fun onlyUnavailableAndPrivateCannotRetry() {
        assertFalse(ErrorCopy.canRetry(DownloadErrorKind.Unavailable))
        assertFalse(ErrorCopy.canRetry(DownloadErrorKind.Private))
        (DownloadErrorKind.entries - DownloadErrorKind.Unavailable - DownloadErrorKind.Private)
            .forEach { assertTrue(it.name, ErrorCopy.canRetry(it)) }
        assertTrue(ErrorCopy.canRetry(null))
    }
}
