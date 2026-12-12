package app.unchuko.download

import app.unchuko.data.entities.MediaKind
import app.unchuko.engine.DownloadErrorKind
import app.unchuko.engine.Selection
import org.junit.Test
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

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
    fun kindComesFromTheProducedFile() {
        // Best / Video on an audio-only site (JioSaavn, SoundCloud, Bandcamp): yt-dlp falls back to an audio file.
        for (ext in listOf("m4a", "mp3", "opus", "oga", "flac", "wav", "aac", "mka", "weba")) {
            assertEquals(MediaKind.Audio, LibraryMapping.kindOf(Selection.Best, File("x [id].$ext")) { error("no probe for $ext") }, ext)
            assertEquals(MediaKind.Audio, LibraryMapping.kindOf(Selection.Video("1", 720, "mp4"), File("x.$ext")) { true }, ext)
        }
        // Ambiguous containers: the track probe decides.
        for (ext in listOf("webm", "mp4", "mkv", "m4v", "ogg", "mov", "3gp")) {
            assertEquals(MediaKind.Audio, LibraryMapping.kindOf(Selection.Best, File("x.$ext")) { false }, ext)
            assertEquals(MediaKind.Video, LibraryMapping.kindOf(Selection.Best, File("x.$ext")) { true }, ext)
            // Probe failed: keep the selection's kind.
            assertEquals(MediaKind.Video, LibraryMapping.kindOf(Selection.Best, File("x.$ext")) { null }, ext)
        }
        // Video-only extensions never need a probe.
        assertEquals(MediaKind.Video, LibraryMapping.kindOf(Selection.Best, File("x.ts")) { error("probed") })
        // Explicit audio selections stay audio, without a probe (an audio-only webm or mp4 is still audio).
        assertEquals(MediaKind.Audio, LibraryMapping.kindOf(Selection.Audio("251", "webm"), File("x.webm")) { error("probed") })
        assertEquals(MediaKind.Audio, LibraryMapping.kindOf(Selection.AudioMp3(), File("x.mp3")) { error("probed") })
    }

    @Test
    fun collectionKindFollowsAudioExtensions() {
        assertEquals(MediaKind.Audio, LibraryMapping.collectionKind(File("a.m4a"), MediaKind.Video))
        assertEquals(MediaKind.Audio, LibraryMapping.collectionKind(File("a.OPUS"), MediaKind.Video))
        assertEquals(MediaKind.Video, LibraryMapping.collectionKind(File("a.mp4"), MediaKind.Video))
        assertEquals(MediaKind.Audio, LibraryMapping.collectionKind(File("a.webm"), MediaKind.Audio))
    }

    @Test
    fun audioFromBestIsLabelledAsAudio() {
        assertEquals("M4A", LibraryMapping.formatLabel(Selection.Best, File("a [x].m4a"), MediaKind.Audio))
        assertEquals("WEBM", LibraryMapping.formatLabel(Selection.Video("1", 720, "webm"), File("a [x].webm"), MediaKind.Audio))
        assertEquals("Best · MP4", LibraryMapping.formatLabel(Selection.Best, File("a [x].mp4"), MediaKind.Video))
    }

    @Test
    fun mimeNeverPairsVideoWithAnAudioExtension() {
        val audioExts = listOf("m4a", "mp3", "opus", "oga", "flac", "wav", "aac", "mka", "weba")
        for (ext in audioExts) for (guess in listOf(null, "audio/x-$ext", "video/mp4")) {
            val mime = MediaStorePublisher.mimeFor(ext, MediaKind.Video, guess)
            assertTrue(mime.startsWith("audio/"), "$ext -> $mime")
        }
    }

    /** Every extension the app can produce, both kinds: a MIME MediaProvider knows (MimeTypeMap has an extension). */
    @Test
    fun mimeTable() {
        val audio = mapOf(
            "m4a" to "audio/mp4", "mp4" to "audio/mp4", "m4v" to "audio/mp4", "mov" to "audio/mp4",
            "mp3" to "audio/mpeg", "opus" to "audio/ogg", "ogg" to "audio/ogg", "oga" to "audio/ogg",
            "flac" to "audio/flac", "wav" to "audio/wav", "aac" to "audio/aac",
            "mka" to "audio/x-matroska", "mkv" to "audio/x-matroska", "webm" to "audio/webm", "weba" to "audio/webm",
            "3gp" to "audio/3gpp", "" to "audio/mpeg", "xyz" to "audio/mpeg",
        )
        val video = mapOf(
            "mp4" to "video/mp4", "m4v" to "video/mp4", "" to "video/mp4", "xyz" to "video/mp4",
            "webm" to "video/webm", "mkv" to "video/x-matroska", "mov" to "video/quicktime",
            "ts" to "video/mp2t", "m2ts" to "video/mp2t", "flv" to "video/x-flv", "3gp" to "video/3gpp",
            "avi" to "video/avi", "ogg" to "video/ogg", "ogv" to "video/ogg",
            // Audio extensions: the audio MIME, never video/<ext>.
            "m4a" to "audio/mp4", "mp3" to "audio/mpeg", "opus" to "audio/ogg", "flac" to "audio/flac",
            "wav" to "audio/wav", "aac" to "audio/aac", "mka" to "audio/x-matroska",
        )
        audio.forEach { (ext, mime) -> assertEquals(mime, MediaStorePublisher.mimeFor(ext, MediaKind.Audio, null), "audio $ext") }
        video.forEach { (ext, mime) -> assertEquals(mime, MediaStorePublisher.mimeFor(ext, MediaKind.Video, null), "video $ext") }
    }

    /** The DISPLAY_NAME passed to MediaStore and its MIME pair up, so MediaProvider adds no second extension. */
    @Test
    fun publishedNamePairsWithItsMime() {
        val audio = mapOf(
            "Song [id].mp4" to "Song [id].m4a", "Song [id].M4V" to "Song [id].m4a", "Song [id].mov" to "Song [id].m4a",
            "Song [id].mkv" to "Song [id].mka",
            "Song [id].m4a" to "Song [id].m4a", "Song [id].mka" to "Song [id].mka", "Song [id].opus" to "Song [id].opus",
            "Song [id].ogg" to "Song [id].ogg", "Song [id].weba" to "Song [id].weba", "Song [id].webm" to "Song [id].webm",
            "Song [id].mp3" to "Song [id].mp3", "Song [id].flac" to "Song [id].flac", "noext" to "noext",
        )
        audio.forEach { (input, expected) -> assertEquals(expected, MediaStorePublisher.publishedName(input, MediaKind.Audio), input) }
        // Never a double extension.
        audio.values.forEach { assertTrue(it.count { c -> c == '.' } <= 1, it) }
        // Video names are untouched.
        listOf("Clip [id].mp4", "Clip [id].mkv", "Clip [id].webm").forEach {
            assertEquals(it, MediaStorePublisher.publishedName(it, MediaKind.Video))
        }
        assertEquals("audio/mp4", MediaStorePublisher.mimeFor("m4a", MediaKind.Audio, null))
        assertEquals("audio/x-matroska", MediaStorePublisher.mimeFor("mka", MediaKind.Audio, null))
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
