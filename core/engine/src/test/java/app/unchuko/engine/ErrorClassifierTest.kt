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

    @Test
    fun classifiesUnavailableFromYoutubeStrings() {
        listOf(
            "ERROR: [youtube] 8d3Fz2kQmLs: Video unavailable",
            "ERROR: [youtube] 8d3Fz2kQmLs: Video unavailable. This video is not available",
            "ERROR: [youtube] 8d3Fz2kQmLs: This video is not available",
            "ERROR: [youtube] 8d3Fz2kQmLs: Video unavailable. This video has been removed by the uploader",
            "ERROR: [youtube] 8d3Fz2kQmLs: Video unavailable. This video is not available in your country",
            "ERROR: [youtube] 8d3Fz2kQmLs: Video unavailable. The uploader has blocked it in your country",
            "ERROR: [youtube] 8d3Fz2kQmLs: Video unavailable. This video contains content from SME, who has blocked it in your country on copyright grounds",
        ).forEach { stderr ->
            assertEquals(stderr, DownloadErrorKind.Unavailable, ErrorClassifier.classify(stderr))
            assertEquals(stderr, DownloadErrorKind.Unavailable, ErrorClassifier.classify(stderr, fetch = true))
        }
    }

    @Test
    fun classifiesPrivateEvenWithSignInHint() {
        val stderr = "ERROR: [youtube] 8d3Fz2kQmLs: Private video. Sign in if you've been granted access to this video. " +
            "Use --cookies-from-browser or --cookies for the authentication."
        assertEquals(DownloadErrorKind.Private, ErrorClassifier.classify(stderr))
    }

    @Test
    fun unavailableWithSignInHintIsStillUnavailable() {
        val stderr = "ERROR: [youtube] 8d3Fz2kQmLs: Video unavailable. This content isn't available. " +
            "Use --cookies-from-browser or --cookies for the authentication."
        assertEquals(DownloadErrorKind.Unavailable, ErrorClassifier.classify(stderr))
    }

    @Test
    fun youtubeRateLimitIsNotUnavailable() {
        // YouTube's rate limit is worded like an unavailable video, but it passes.
        val stderr = "ERROR: [youtube] 8d3Fz2kQmLs: Video unavailable. This content isn't available, try again later."
        assertEquals(DownloadErrorKind.NeedsLogin, ErrorClassifier.classify(stderr))
    }
}
