package app.unchuko.player

import org.junit.Test
import kotlin.test.assertTrue
import kotlin.test.assertFalse

class MediaFilesTest {
    @Test
    fun videoFormatsArePlayable() {
        // Existing formats
        assertTrue(MediaFiles.isPlayable("mp4"))
        assertTrue(MediaFiles.isPlayable("webm"))

        // New video formats
        assertTrue(MediaFiles.isPlayable("mkv"))
        assertTrue(MediaFiles.isPlayable("mov"))
        assertTrue(MediaFiles.isPlayable("ts"))
        assertTrue(MediaFiles.isPlayable("m2ts"))
        assertTrue(MediaFiles.isPlayable("flv"))
        assertTrue(MediaFiles.isPlayable("3gp"))
    }

    @Test
    fun audioFormatsArePlayable() {
        // Existing formats
        assertTrue(MediaFiles.isPlayable("m4a"))
        assertTrue(MediaFiles.isPlayable("mp3"))
        assertTrue(MediaFiles.isPlayable("ogg"))
        assertTrue(MediaFiles.isPlayable("opus"))

        // New audio formats
        assertTrue(MediaFiles.isPlayable("mka"))
        assertTrue(MediaFiles.isPlayable("aac"))
        assertTrue(MediaFiles.isPlayable("flac"))
        assertTrue(MediaFiles.isPlayable("wav"))
    }

    @Test
    fun unknownExtensionIsPlayable() {
        // null extension = unknown = assume playable
        assertTrue(MediaFiles.isPlayable(null))
    }

    @Test
    fun nonPlayableFormatIsNotPlayable() {
        assertFalse(MediaFiles.isPlayable("txt"))
        assertFalse(MediaFiles.isPlayable("pdf"))
        assertFalse(MediaFiles.isPlayable("avi"))
    }
}
