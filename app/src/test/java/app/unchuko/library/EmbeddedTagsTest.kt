package app.unchuko.library

import androidx.media3.extractor.metadata.id3.CommentFrame
import androidx.media3.extractor.metadata.id3.TextInformationFrame
import androidx.media3.extractor.metadata.id3.UrlLinkFrame
import androidx.media3.extractor.metadata.vorbis.VorbisComment
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EmbeddedTagsTest {
    private val url = "https://www.youtube.com/watch?v=SO4t-jxcMlQ"

    @Test
    fun mp4CommentAndGenre() {
        // Media3 maps mp4/m4a `©cmt` to a CommentFrame and `©gen` to TCON.
        val tags = EmbeddedTags.from(listOf(
            TextInformationFrame("TIT2", null, listOf("Title")),
            CommentFrame("und", url, url),
            TextInformationFrame("TCON", null, listOf("Music")),
        ))
        assertEquals(EmbeddedTags(url, "Music"), tags)
    }

    @Test
    fun id3PurlAndUrlFrames() {
        assertEquals(url, EmbeddedTags.from(listOf(TextInformationFrame("TXXX", "purl", listOf(url)))).sourceUrl)
        assertEquals(url, EmbeddedTags.from(listOf(UrlLinkFrame("WXXX", "purl", url))).sourceUrl)
        assertEquals(url, EmbeddedTags.from(listOf(UrlLinkFrame("WOAS", null, url))).sourceUrl)
        assertEquals(url, EmbeddedTags.from(listOf(UrlLinkFrame("WOAF", null, url))).sourceUrl)
        // Artist / publisher / payment links are not the source page.
        listOf("WOAR", "WPUB", "WPAY", "WCOM").forEach {
            assertNull(it, EmbeddedTags.from(listOf(UrlLinkFrame(it, null, "https://artist.example/"))).sourceUrl)
        }
    }

    @Test
    fun matroskaIsSkipped() {
        assertEquals(false, EmbeddedTags.readable("Clip [a].webm"))
        assertEquals(false, EmbeddedTags.readable("Clip [a].MKV"))
        assertEquals(false, EmbeddedTags.readable("Song.mka"))
        assertEquals(true, EmbeddedTags.readable("Clip [a].mp4"))
        assertEquals(true, EmbeddedTags.readable("Song.mp3"))
        assertEquals(true, EmbeddedTags.readable("Song.opus"))
    }

    @Test
    fun runReaderSkipsMatroskaWithoutReading() = runBlocking {
        var reads = 0
        val reader = RunTagReader(timeoutMs = 1_000) { reads++; EmbeddedTags(url) }
        assertNull(reader.tagsFor("Clip.webm", "content://t/Clip.webm"))
        assertEquals(EmbeddedTags(url), reader.tagsFor("Clip.mp4", "content://t/Clip.mp4"))
        assertEquals(1, reads)
    }

    @Test
    fun runReaderGivesUpAfterTheFirstTimeout() = runBlocking {
        val reads = mutableListOf<String>()
        val reader = RunTagReader(timeoutMs = 50) { uri ->
            reads += uri
            if (uri.endsWith("stall.mp4")) delay(60_000)
            EmbeddedTags(url)
        }
        assertEquals(EmbeddedTags(url), reader.tagsFor("a.mp4", "content://t/a.mp4"))
        assertNull(reader.tagsFor("stall.mp4", "content://t/stall.mp4")) // timed out, cancelled
        assertTrue(reader.gaveUp)
        assertNull(reader.tagsFor("b.mp4", "content://t/b.mp4")) // not even tried
        assertEquals(listOf("content://t/a.mp4", "content://t/stall.mp4"), reads)
    }

    @Test
    fun runReaderKeepsGoingWhenAFileHasNoTags() = runBlocking {
        val reader = RunTagReader(timeoutMs = 1_000) { null }
        assertNull(reader.tagsFor("a.mp4", "content://t/a.mp4"))
        assertFalse(reader.gaveUp)
    }

    @Test
    fun vorbisComments() {
        val tags = EmbeddedTags.from(listOf(VorbisComment("PURL", url), VorbisComment("GENRE", "Music")))
        assertEquals(EmbeddedTags(url, "Music"), tags)
    }

    @Test
    fun descriptionIsNotAUrl() {
        val tags = EmbeddedTags.from(listOf(
            CommentFrame("und", "", "Check out https://example.com and subscribe"),
            CommentFrame("und", "", "  $url  "),
        ))
        assertEquals(url, tags.sourceUrl) // the plain URL, trimmed; the description is skipped
        assertNull(EmbeddedTags.from(emptyList()).sourceUrl)
        assertNull(EmbeddedTags.from(listOf(CommentFrame("und", "", "no link"))).sourceUrl)
    }
}
