package app.unchuko.download

import app.unchuko.engine.DownloadErrorKind
import app.unchuko.engine.siteKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Sharing an Instagram photo post: explain it, don't say "Something went wrong". */
class ErrorCopyNoMediaTest {
    @Test
    fun titleAndPrimary() {
        assertEquals("No video or audio here", ErrorCopy.sheetTitle(DownloadErrorKind.NoMedia, "Instagram"))
        assertEquals("Close", ErrorCopy.sheetPrimary(DownloadErrorKind.NoMedia, "Instagram"))
        assertNull(ErrorCopy.button(DownloadErrorKind.NoMedia, "Instagram"))
    }

    @Test
    fun instagramHint() {
        assertEquals(
            "Only videos and music can be downloaded. Choose a video, reel or audio post.",
            ErrorCopy.sheetBody(DownloadErrorKind.NoMedia, siteKey("https://www.instagram.com/p/C9xYz1AbCdE/")),
        )
    }

    @Test
    fun genericHint() {
        assertEquals(
            "Only videos and music can be downloaded. Choose a link to a video or song.",
            ErrorCopy.sheetBody(DownloadErrorKind.NoMedia, "example.com"),
        )
        assertEquals(
            "Only videos and music can be downloaded. Choose a link to a video or song.",
            ErrorCopy.sheetBody(DownloadErrorKind.NoMedia, null),
        )
    }

    @Test
    fun otherKindsUnchanged() {
        assertEquals("Try again", ErrorCopy.sheetPrimary(DownloadErrorKind.Unknown, "X"))
        assertEquals("Update & retry", ErrorCopy.sheetPrimary(DownloadErrorKind.ExtractorOutdated, "X"))
        assertNull(ErrorCopy.sheetBody(DownloadErrorKind.Unknown, "instagram.com"))
    }

    @Test
    fun emptyYoutubeMusicArtistExplainsArtistPages() {
        assertEquals(
            "YouTube Music artist pages can't be downloaded as a whole. " +
                "Open one of the artist's albums or playlists and share that instead.",
            ErrorCopy.emptyPlaylistBody("https://music.youtube.com/channel/UCeBxx7m7yrwSyvpVpKcMI8w"),
        )
    }

    @Test
    fun everythingElseEmptySaysEmptyOrPrivate() {
        listOf(
            "https://www.youtube.com/playlist?list=PLprivate",
            "https://www.youtube.com/@someone",
            "https://www.tiktok.com/@user",
            "https://www.reddit.com/user/x",
        ).forEach { assertEquals(it, "This playlist is empty or private.", ErrorCopy.emptyPlaylistBody(it)) }
    }
}
