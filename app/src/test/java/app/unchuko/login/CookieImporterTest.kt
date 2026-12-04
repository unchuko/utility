package app.unchuko.login

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CookieImporterTest {
    @Test
    fun convertsHeaderToNetscape() {
        val out = CookieImporter.fromWebView("a=1; b=2", "instagram.com", nowSec = 1_700_000_000L)
        val lines = out.lines().filter { it.isNotEmpty() }
        assertEquals(2, lines.size)
        lines.forEach { assertTrue(it, it.startsWith(".instagram.com\tTRUE\t/\tTRUE\t")) }
        val a = lines[0].split("\t")
        assertEquals(7, a.size)
        assertTrue(a[4].toLong() > 1_700_000_000L)
        assertEquals("a", a[5])
        assertEquals("1", a[6])
        assertEquals(listOf("b", "2"), lines[1].split("\t").takeLast(2))
        // Values with '=' keep everything after the first '='; empties and tab/newline injection are dropped.
        val tricky = CookieImporter.fromWebView("tok=x=y;  ; bad\tname=1; c=line\nbreak; d=", "x.com", 0)
            .lines().filter { it.isNotEmpty() }
        assertEquals(listOf(".x.com\tTRUE\t/\tTRUE\t${CookieImporter.WEBVIEW_COOKIE_TTL_SEC}\ttok\tx=y", ".x.com\tTRUE\t/\tTRUE\t${CookieImporter.WEBVIEW_COOKIE_TTL_SEC}\td\t"), tricky)
        assertEquals("", CookieImporter.fromWebView("", "x.com", 0))
    }

    @Test
    fun splitsNetscapeFileByDomain() {
        val file = listOf(
            "# Netscape HTTP Cookie File",
            "# This is a generated file!  Do not edit.",
            "",
            ".instagram.com\tTRUE\t/\tTRUE\t1999999999\tsessionid\tabc",
            "www.instagram.com\tFALSE\t/\tTRUE\t1999999999\tcsrftoken\tdef",
            "#HttpOnly_.youtube.com\tTRUE\t/\tTRUE\t1999999999\tSID\tghi",
            ".m.facebook.com\tTRUE\t/\tTRUE\t0\tc_user\t42",
            "music.youtube.com\tFALSE\t/\tTRUE\t1999999999\tPREF\tx",
            "broken line without tabs",
            ".x.com\tTRUE\t/\tTRUE\tnotanumber\tauth\tz",
        ).joinToString("\r\n")
        val byDomain = CookieImporter.fromNetscapeFile(file)
        assertEquals(setOf("instagram.com", "youtube.com", "facebook.com", "music.youtube.com"), byDomain.keys)
        assertEquals(
            ".instagram.com\tTRUE\t/\tTRUE\t1999999999\tsessionid\tabc\nwww.instagram.com\tFALSE\t/\tTRUE\t1999999999\tcsrftoken\tdef",
            byDomain["instagram.com"],
        )
        assertEquals("#HttpOnly_.youtube.com\tTRUE\t/\tTRUE\t1999999999\tSID\tghi", byDomain["youtube.com"])
        assertEquals(".m.facebook.com\tTRUE\t/\tTRUE\t0\tc_user\t42", byDomain["facebook.com"])
        assertTrue(CookieImporter.fromNetscapeFile("").isEmpty())
        assertTrue(CookieImporter.fromNetscapeFile("<html>not cookies</html>").isEmpty())
    }

    @org.junit.Test
    fun partialImportReportsNOfM() {
        kotlin.test.assertEquals("Imported cookies for 1 of 3 sites", importMessage(ImportResult.Imported(1, 3)))
        kotlin.test.assertEquals("Imported cookies for 2 sites", importMessage(ImportResult.Imported(2)))
        kotlin.test.assertEquals("Couldn't save cookies", importMessage(ImportResult.VaultFailed))
    }
}
