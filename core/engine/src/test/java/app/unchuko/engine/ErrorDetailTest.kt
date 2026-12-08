package app.unchuko.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class ErrorDetailTest {
    @Test
    fun redactsSignedGooglevideoQueryButKeepsHostAndPath() {
        val s = ErrorDetail.redact(
            "ERROR: unable to download video data: HTTP Error 403: Forbidden " +
                "https://rr3---sn-a5mekn6s.googlevideo.com/videoplayback?expire=1796000000&ei=abc&ip=1.2.3.4" +
                "&id=o-AB&itag=137&sig=AJfQdSswRQIhAKx&lsig=AG3C_xAwRg&n=zXyQ"
        )
        assertTrue(s, s.contains("https://rr3---sn-a5mekn6s.googlevideo.com/videoplayback?<redacted>"))
        assertFalse(s, s.contains("AJfQdSswRQIhAKx"))
        assertFalse(s, s.contains("1.2.3.4"))
        assertTrue(s, s.contains("HTTP Error 403: Forbidden"))
    }

    @Test
    fun keepsPlainWatchUrls() {
        val line = "ERROR: [youtube] dQw4w9WgXcQ: Requested format is not available https://www.youtube.com/watch?v=dQw4w9WgXcQ&list=PL1"
        assertEquals(line, ErrorDetail.redact(line))
    }

    @Test
    fun redactsCookiesTokensAndAuth() {
        val s = ErrorDetail.redact(
            """
            [debug] Cookie: SID=abc123; HSID=def456; __Secure-3PSID=ghi789
            Set-Cookie: YSC=xyz; path=/
            Authorization: SAPISIDHASH 1796_abcdef
            header Bearer eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxIn0.sig
            {"token": "s3cr3t", "visitor_data": "Cgt2aXNpdG9y", "po_token=MnQ1ZDc"}
            access_token=abc.def&other=1
            """.trimIndent()
        )
        listOf("abc123", "def456", "ghi789", "YSC=xyz", "SAPISIDHASH", "eyJhbGci", "s3cr3t", "Cgt2aXNpdG9y", "MnQ1ZDc", "abc.def")
            .forEach { assertFalse("$it leaked in:\n$s", s.contains(it)) }
        assertTrue(s.contains("Cookie: <redacted>"))
        assertTrue(s.contains("Authorization: <redacted>"))
    }

    @Test
    fun redactsNetscapeCookieFileLines() {
        val s = ErrorDetail.redact(
            "reading cookies\n.youtube.com\tTRUE\t/\tTRUE\t1796000000\tLOGIN_INFO\tAFmmF2swRQIgSecretValue\ndone"
        )
        assertFalse(s, s.contains("AFmmF2swRQIgSecretValue"))
        assertFalse(s, s.contains("LOGIN_INFO"))
        assertTrue(s, s.startsWith("reading cookies\n<cookie line <redacted>>\ndone"))
    }

    @Test
    fun redactsLongOpaqueBlobs() {
        val blob = "CgtVbGdKZ1RhX3lOcyiP2ZK4BjIKCgJERRIEEgAgYQCgtVbGdKZ1RhX3lOcyiP2ZK4Bj"
        val s = ErrorDetail.redact("visitor $blob")
        assertFalse(s, s.contains(blob))
    }

    @Test
    fun redactsOutputFileNamesButKeepsDirAndExtension() {
        val dir = "/data/user/0/app.unchuko/files/staging/12"
        val s = ErrorDetail.redact(
            """
            [download] Destination: $dir/My Secret Song [dQw4w9WgXcQ].f137.mp4
            [Merger] Merging formats into "$dir/My Secret Song [dQw4w9WgXcQ].mp4"
            [download] $dir/Don't Tell [abc].m4a has already been downloaded
            ERROR: Postprocessing: Unable to rename file $dir/Other Title [x1].webm.part: No such file
            ERROR: unable to open for writing: [Errno 2] No such file or directory: '$dir/Last One [zz].mp4'
            """.trimIndent()
        )
        listOf("My Secret Song", "Don't Tell", "Other Title", "Last One").forEach { assertFalse("$it leaked:\n$s", s.contains(it)) }
        assertTrue(s, s.contains("[download] Destination: <file>.mp4"))
        assertTrue(s, s.contains("[Merger] Merging formats into \"<file>.mp4\""))
        assertTrue(s, s.contains("[download] <file>.m4a has already been downloaded"))
        assertTrue(s, s.contains("rename file $dir/<file>.part: No such file"))
        assertTrue(s, s.contains("No such file or directory: '$dir/<file>.mp4'"))
    }

    @Test
    fun fileRedactionLeavesTheErrorAndUrlsAlone() {
        val line = "ERROR: [youtube] dQw4w9WgXcQ: Requested format is not available. https://example.com/a/b.jpg"
        assertEquals(line, ErrorDetail.redact(line))
    }

    @Test
    fun redactsSignedPathSegmentsAndIps() {
        val s = ErrorDetail.redact(
            "[hls] https://manifest.googlevideo.com/api/manifest/hls_playlist/expire/1796000000/ei/abcd/ip/2a00:1450::1" +
                "/id/xyz/sig/AOq0QJ8wRAIg/lsig/AG3C_x/playlist/index.m3u8 from 203.0.113.7"
        )
        listOf("1796000000", "2a00:1450::1", "AOq0QJ8wRAIg", "AG3C_x", "203.0.113.7").forEach { assertFalse("$it leaked: $s", s.contains(it)) }
        assertTrue(s, s.contains("/ip/<redacted>/"))
        assertTrue(s, s.contains("/playlist/index.m3u8"))
        assertTrue(s, s.contains("from <ip>"))
    }

    @Test
    fun redactsReprEscapedCookieLines() {
        val s = ErrorDetail.redact(
            "WARNING: skipping cookie file entry due to invalid length 6: '.youtube.com\\tTRUE\\t/\\tTRUE\\t1796000000\\tSID\\tg.a000secret\\n'"
        )
        assertFalse(s, s.contains("g.a000secret"))
        assertTrue(s, s.startsWith("WARNING: skipping cookie file entry due to invalid length 6: '<cookie line <redacted>>"))
    }

    @Test
    fun tailKeepsLastTwentyLines() {
        val raw = (1..50).joinToString("\n") { "line $it" }
        val t = ErrorDetail.tail(raw)
        assertEquals(20, t.lines().size)
        assertEquals("line 31", t.lines().first())
        assertEquals("line 50", t.lines().last())
    }

    @Test
    fun capKeepsTheEndWithinTwoKilobytes() {
        val raw = "x".repeat(5000) + "ERROR: the real reason"
        val c = ErrorDetail.cap(raw)
        assertEquals(ErrorDetail.MAX_CHARS, c.length)
        assertTrue(c.startsWith("…"))
        assertTrue(c.endsWith("ERROR: the real reason"))
        assertEquals("short", ErrorDetail.cap("short"))
    }

    @Test
    fun formatTailsRedactsAndCaps() {
        val raw = (1..30).joinToString("\n") { "WARNING: noise $it " + "y".repeat(200) } +
            "\nERROR: HTTP 403 https://x.googlevideo.com/videoplayback?sig=SECRET"
        val f = ErrorDetail.format(raw)
        assertTrue(f.length <= ErrorDetail.MAX_CHARS)
        assertTrue(f.endsWith("ERROR: HTTP 403 https://x.googlevideo.com/videoplayback?<redacted>"))
        assertFalse(f.contains("SECRET"))
    }

    @Test
    fun describesEngineFailureByStderrAndOthersByType() {
        assertEquals("ERROR: boom", ErrorDetail.describe(EngineFailure(DownloadErrorKind.Unknown, "ERROR: boom")))
        assertEquals("IOException: disk gone", ErrorDetail.describe(IOException("disk gone")))
        assertEquals("IllegalStateException", ErrorDetail.describe(IllegalStateException()))
    }

    @Test
    fun shareTrackingParamsAreStrippedAndTheRestKept() {
        assertEquals(
            "ERROR: [youtube] abc: Video unavailable https://youtu.be/abc",
            ErrorDetail.redact("ERROR: [youtube] abc: Video unavailable https://youtu.be/abc?si=Xy12AbCdEfGh"),
        )
        assertEquals(
            "fetching https://www.youtube.com/watch?v=abc&t=42 failed",
            ErrorDetail.redact("fetching https://www.youtube.com/watch?v=abc&si=Xy12AbCd&pp=ygUFaGVsbG8&feature=share&t=42 failed"),
        )
        assertEquals(
            "ERROR: [Instagram] xyz: login required https://www.instagram.com/reel/xyz/",
            ErrorDetail.redact("ERROR: [Instagram] xyz: login required https://www.instagram.com/reel/xyz/?igsh=MWQ1ZGUxMzBkMA=="),
        )
        assertEquals(
            "https://example.com/p?id=7",
            ErrorDetail.redact("https://example.com/p?utm_source=ig&id=7&igshid=abc&fbclid=IwAR0x&gclid=Cj0K&utm_medium=copy_link"),
        )
        // Other feature= values are not share tracking.
        assertEquals("https://www.youtube.com/watch?v=abc&feature=youtu.be", ErrorDetail.redact("https://www.youtube.com/watch?v=abc&feature=youtu.be"))
    }
}
