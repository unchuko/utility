package app.unchuko.engine

import org.junit.Assert.*
import org.junit.Test

class ErrorClassifierTest {

    @Test
    fun classifiesNoSpace() {
        val stderr = "ERROR: [Errno 28] No space left on device"
        assertEquals(DownloadErrorKind.NoSpace, ErrorClassifier.classify(stderr))
    }

    @Test
    fun classifiesLogin() {
        val stderr = "ERROR: [Instagram] abc: Requested content is not available, rate-limit reached or login required. Use --cookies"
        assertEquals(DownloadErrorKind.NeedsLogin, ErrorClassifier.classify(stderr))
    }

    @Test
    fun classifiesOutdated() {
        val stderr = "ERROR: [youtube] x: nsig extraction failed: You may experience throttling"
        assertEquals(DownloadErrorKind.ExtractorOutdated, ErrorClassifier.classify(stderr))
    }

    @Test
    fun classifiesUnknown() {
        val stderr = "boom"
        assertEquals(DownloadErrorKind.Unknown, ErrorClassifier.classify(stderr))
    }

    @Test
    fun classifiesNoMediaOnFetch() {
        listOf(
            "ERROR: [Instagram] C9xYz1AbCdE: There is no video in this post",
            "ERROR: [twitter] 1789: No video could be found in this tweet",
            "ERROR: [facebook] 123: No video formats found!; please report this issue on  https://github.com/yt-dlp/yt-dlp/issues?q= , filling out the appropriate issue template",
            "ERROR: [Instagram] DAbc: This post has no video",
        ).forEach { stderr ->
            assertEquals(stderr, DownloadErrorKind.NoMedia, ErrorClassifier.classify(stderr, fetch = true))
        }
    }

    @Test
    fun youtubeRequestedFormatUnavailableStaysUnknownOnFetch() {
        // On YouTube this means blocked/outdated client, not "no media": keep "Try again".
        val stderr = "ERROR: [youtube] abc: Requested format is not available. Use --list-formats for a list of available formats"
        assertEquals(DownloadErrorKind.Unknown, ErrorClassifier.classify(stderr, fetch = true))
    }

    @Test
    fun noMediaPatternsDuringDownloadAreNotNoMedia() {
        val stderr = "ERROR: [Instagram] C9x: There is no video in this post"
        assertEquals(DownloadErrorKind.Unknown, ErrorClassifier.classify(stderr))
        val report = "ERROR: [facebook] 123: No video formats found!; please report this issue on https://github.com/yt-dlp/yt-dlp/issues"
        assertEquals(DownloadErrorKind.ExtractorOutdated, ErrorClassifier.classify(report, fetch = false))
    }

    @Test
    fun loginStillWinsOverNoMediaOnFetch() {
        val stderr = "ERROR: [Instagram] abc: There is no video in this post. Requested content is not available, rate-limit reached or login required. Use --cookies"
        assertEquals(DownloadErrorKind.NeedsLogin, ErrorClassifier.classify(stderr, fetch = true))
    }
}
