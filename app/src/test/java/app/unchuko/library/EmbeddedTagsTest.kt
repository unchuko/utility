package app.unchuko.library

import androidx.media3.extractor.metadata.id3.CommentFrame
import androidx.media3.extractor.metadata.id3.TextInformationFrame
import androidx.media3.extractor.metadata.id3.UrlLinkFrame
import androidx.media3.extractor.metadata.vorbis.VorbisComment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
