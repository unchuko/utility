package app.unchuko.music

import org.junit.Assert.assertEquals
import org.junit.Test

class LrcParserTest {
    @Test
    fun parsesTimestamps() {
        assertEquals(listOf(LyricLine(12_500, "Hello")), LrcParser.parse("[00:12.50]Hello"))
    }

    @Test
    fun multipleTags() {
        assertEquals(
            listOf(LyricLine(1_000, "x"), LyricLine(5_000, "x")),
            LrcParser.parse("[00:01.00][00:05.00]x"),
        )
    }

    @Test
    fun ignoresMetadataTags() {
        assertEquals(listOf(LyricLine(2_000, "Midnight")), LrcParser.parse("[ar:M83]\n[ti:Midnight City]\n[00:02.00]Midnight"))
    }
}
