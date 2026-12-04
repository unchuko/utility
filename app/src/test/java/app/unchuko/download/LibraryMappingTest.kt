package app.unchuko.download

import app.unchuko.data.entities.MediaKind
import app.unchuko.engine.DownloadErrorKind
import app.unchuko.engine.Selection
import org.junit.Test
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertNull

class LibraryMappingTest {
    @Test
    fun formatLabels() {
        assertEquals("1080p · MP4", LibraryMapping.formatLabel(Selection.Video("137", 1080, "mp4"), File("a [x].mp4")))
        assertEquals("MP3 · 320 kbps", LibraryMapping.formatLabel(Selection.AudioMp3(320), File("a [x].mp3")))
        assertEquals("Best · MP4", LibraryMapping.formatLabel(Selection.Best, File("a [x].mp4")))
        assertEquals("M4A", LibraryMapping.formatLabel(Selection.Audio("140", "m4a"), File("a [x].m4a")))
    }

    @Test
    fun kindAndMediaId() {
        assertEquals(MediaKind.Audio, LibraryMapping.kindOf(Selection.AudioMp3()))
        assertEquals(MediaKind.Audio, LibraryMapping.kindOf(Selection.Audio("140", "m4a")))
        assertEquals(MediaKind.Video, LibraryMapping.kindOf(Selection.Best))
        assertEquals("dQw4w9WgXcQ", LibraryMapping.mediaId(File("/s/1/Never [Gonna] Give [dQw4w9WgXcQ].mp4")))
        assertNull(LibraryMapping.mediaId(File("/s/1/plain.mp4")))
    }

    @Test
    fun mimeForAudioWebmIsAudio() {
        // `guessed` is what MimeTypeMap returns for the extension on a device.
        assertEquals("audio/webm", MediaStorePublisher.mimeFor("webm", MediaKind.Audio, guessed = "video/webm"))
        assertEquals("audio/ogg", MediaStorePublisher.mimeFor("opus", MediaKind.Audio, guessed = null))
        assertEquals("audio/mp4", MediaStorePublisher.mimeFor("m4a", MediaKind.Audio, guessed = "video/mp4"))
        assertEquals("audio/mpeg", MediaStorePublisher.mimeFor("mp3", MediaKind.Audio, guessed = "audio/mpeg"))
        assertEquals("audio/mpeg", MediaStorePublisher.mimeFor("MP3", MediaKind.Audio, guessed = null))
        assertEquals("audio/mpeg", MediaStorePublisher.mimeFor("", MediaKind.Audio, guessed = null))
        assertEquals("video/webm", MediaStorePublisher.mimeFor("webm", MediaKind.Video, guessed = "audio/webm"))
        assertEquals("video/mp4", MediaStorePublisher.mimeFor("mp4", MediaKind.Video, guessed = "video/mp4"))
        assertEquals("video/x-matroska", MediaStorePublisher.mimeFor("mkv", MediaKind.Video, guessed = "video/x-matroska"))
        assertEquals("video/mp4", MediaStorePublisher.mimeFor("", MediaKind.Video, guessed = null))
    }

    @Test
    fun mimeForNewVideoFormats() {
        assertEquals("video/quicktime", MediaStorePublisher.mimeFor("mov", MediaKind.Video, guessed = null))
        assertEquals("video/mp2t", MediaStorePublisher.mimeFor("ts", MediaKind.Video, guessed = null))
        assertEquals("video/mp2t", MediaStorePublisher.mimeFor("m2ts", MediaKind.Video, guessed = null))
        assertEquals("video/x-flv", MediaStorePublisher.mimeFor("flv", MediaKind.Video, guessed = null))
        assertEquals("video/3gpp", MediaStorePublisher.mimeFor("3gp", MediaKind.Video, guessed = null))
        // mkv already tested above
    }

    @Test
    fun mimeForNewAudioFormats() {
        assertEquals("audio/x-matroska", MediaStorePublisher.mimeFor("mka", MediaKind.Audio, guessed = null))
        assertEquals("audio/aac", MediaStorePublisher.mimeFor("aac", MediaKind.Audio, guessed = null))
        assertEquals("audio/flac", MediaStorePublisher.mimeFor("flac", MediaKind.Audio, guessed = null))
        assertEquals("audio/wav", MediaStorePublisher.mimeFor("wav", MediaKind.Audio, guessed = null))
    }

    @Test
    fun errorCopyMatchesBrief() {
        assertEquals("Instagram needs sign-in — tap to fix", ErrorCopy.statusLine(DownloadErrorKind.NeedsLogin, "Instagram"))
        assertEquals("Connection lost — will retry", ErrorCopy.statusLine(DownloadErrorKind.Network, "YouTube"))
        assertEquals("Instagram needs you to sign in", ErrorCopy.sheetTitle(DownloadErrorKind.NeedsLogin, "Instagram"))
        assertEquals("Sign in to Instagram", ErrorCopy.button(DownloadErrorKind.NeedsLogin, "Instagram"))
        assertEquals("Update & retry", ErrorCopy.button(DownloadErrorKind.ExtractorOutdated, "X"))
        assertNull(ErrorCopy.button(DownloadErrorKind.GeoBlocked, "X"))
    }
}
