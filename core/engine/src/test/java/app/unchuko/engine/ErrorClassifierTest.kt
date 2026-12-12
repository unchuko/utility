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
            "ERROR: [youtube] 8d3Fz2kQmLs: Video unavailable. This video is no longer available due to a copyright claim on copyright grounds",
        ).forEach { stderr ->
            assertEquals(stderr, DownloadErrorKind.Unavailable, ErrorClassifier.classify(stderr))
            assertEquals(stderr, DownloadErrorKind.Unavailable, ErrorClassifier.classify(stderr, fetch = true))
        }
    }

    @Test
    fun regionBlocksStayGeoBlocked() {
        listOf(
            "ERROR: [youtube] 8d3Fz2kQmLs: Video unavailable. This video is not available in your country",
            "ERROR: [youtube] 8d3Fz2kQmLs: Video unavailable. The uploader has blocked it in your country",
            "ERROR: [youtube] 8d3Fz2kQmLs: Video unavailable. This video contains content from SME, who has blocked it in your country on copyright grounds",
            "ERROR: [youtube] 8d3Fz2kQmLs: The uploader has not made this video available in your country. " +
                "You might want to use a VPN or a proxy server (with --proxy) to workaround.",
            "ERROR: [Dailymotion] x8abc: Geo restricted video",
        ).forEach { assertEquals(it, DownloadErrorKind.GeoBlocked, ErrorClassifier.classify(it)) }
    }

    @Test
    fun privateVideoKeepsTheSignInFix() {
        val stderr = "ERROR: [youtube] 8d3Fz2kQmLs: Private video. Sign in if you've been granted access to this video. " +
            "Use --cookies-from-browser or --cookies for the authentication."
        assertEquals(DownloadErrorKind.NeedsLogin, ErrorClassifier.classify(stderr))
    }

    @Test
    fun ageAndBotChecksStayNeedsLogin() {
        listOf(
            "ERROR: [youtube] 8d3Fz2kQmLs: Sign in to confirm your age. This video may be inappropriate for some users. " +
                "Use --cookies-from-browser or --cookies for the authentication.",
            "ERROR: [youtube] 8d3Fz2kQmLs: Sign in to confirm you’re not a bot. " +
                "Use --cookies-from-browser or --cookies for the authentication.",
        ).forEach {
            assertEquals(it, DownloadErrorKind.NeedsLogin, ErrorClassifier.classify(it))
            assertEquals(it, DownloadErrorKind.NeedsLogin, ErrorClassifier.classify(it, fetch = true))
        }
    }

    /** Intended: YouTube's "Video unavailable" wins over the generic sign-in hint yt-dlp appends. */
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

    @Test
    fun knownDrmSitesAreDrmProtected() {
        // Real bundled yt-dlp 2025.11.12 output for open.spotify.com/track/… (KnownDRMIE).
        val spotify = "ERROR: [DRM] The requested site is known to use DRM protection. It will NOT be supported.\n" +
            "       Please DO NOT open an issue, unless you have evidence that the video is not DRM protected"
        assertEquals(DownloadErrorKind.DrmProtected, ErrorClassifier.classify(spotify, fetch = true))
        assertEquals(DownloadErrorKind.DrmProtected, ErrorClassifier.classify(spotify))
    }

    @Test
    fun inExtractorDrmIsDrmProtected() {
        // InfoExtractor.report_drm via raise_no_formats: must not read as NoMedia on a fetch.
        val stderr = "ERROR: [youtube] abc123: This video is DRM protected"
        assertEquals(DownloadErrorKind.DrmProtected, ErrorClassifier.classify(stderr, fetch = true))
        assertEquals(DownloadErrorKind.DrmProtected, ErrorClassifier.classify(stderr))
    }

    @Test
    fun http4xxIsUnavailableNotNetwork() {
        val tidal = "ERROR: [generic] Unable to download webpage: HTTP Error 404: Not Found (caused by <HTTPError 404: Not Found>)"
        assertEquals(DownloadErrorKind.Unavailable, ErrorClassifier.classify(tidal, fetch = true))
        val gaana = "ERROR: [generic] Unable to download webpage: HTTP Error 410: Gone (caused by <HTTPError 410: Gone>)"
        assertEquals(DownloadErrorKind.Unavailable, ErrorClassifier.classify(gaana, fetch = true))
    }

    @Test
    fun transientHttpErrorsStayNetwork() {
        assertEquals(DownloadErrorKind.Network,
            ErrorClassifier.classify("ERROR: [generic] Unable to download webpage: HTTP Error 429: Too Many Requests"))
        assertEquals(DownloadErrorKind.Network,
            ErrorClassifier.classify("ERROR: [generic] Unable to download webpage: HTTP Error 503: Service Unavailable"))
        assertEquals(DownloadErrorKind.Network,
            ErrorClassifier.classify("ERROR: [generic] Unable to download webpage: HTTP Error 408: Request Timeout"))
        assertEquals(DownloadErrorKind.Network,
            ErrorClassifier.classify("ERROR: Unable to download webpage: <urlopen error timed out>"))
        assertEquals(DownloadErrorKind.ExtractorOutdated,
            ErrorClassifier.classify("ERROR: unable to download video data: HTTP Error 403: Forbidden"))
    }

    // Real yt-dlp 2025.11.12 text (yt_dlp/extractor/youtube/_video.py), printed on ordinary YouTube videos.
    private val tvDrmWarning = "WARNING: [youtube] abc123: Some tv client https formats have been skipped as they are " +
        "DRM protected. The current session may have an experiment that applies DRM to all videos on the tv client. " +
        "See  https://github.com/yt-dlp/yt-dlp/issues/12563  for more details."

    @Test
    fun drmWarningDoesNotHideTheRealError() {
        assertEquals(DownloadErrorKind.NeedsLogin, ErrorClassifier.classify(
            "$tvDrmWarning\nERROR: [youtube] abc123: Sign in to confirm you're not a bot. Use --cookies-from-browser or --cookies", fetch = true))
        assertEquals(DownloadErrorKind.ExtractorOutdated, ErrorClassifier.classify(
            "$tvDrmWarning\nERROR: unable to download video data: HTTP Error 403: Forbidden"))
        assertEquals(DownloadErrorKind.Network, ErrorClassifier.classify(
            "$tvDrmWarning\nERROR: [youtube] abc123: Unable to download webpage: The read operation timed out", fetch = true))
        assertEquals(DownloadErrorKind.Unknown, ErrorClassifier.classify(tvDrmWarning, fetch = true))
    }

    @Test
    fun drmOnlyFromTheErrorLine() {
        assertEquals(DownloadErrorKind.Unknown,
            ErrorClassifier.classify("WARNING: [x] 1: This video is DRM protected\nERROR: something odd"))
        // KnownDRMIE's message continues on a second line; the ERROR line alone decides.
        assertEquals(DownloadErrorKind.DrmProtected, ErrorClassifier.classify(
            "WARNING: x\nERROR: [DRM] The requested site is known to use DRM protection. It will NOT be supported.\n" +
                "       Please DO NOT open an issue, unless you have evidence that the video is not DRM protected"))
    }

    @Test
    fun pageGoneOnlyFromTheFinalErrorLine() {
        // A fragment / subtitle / thumbnail 404 warning, then a timeout: still Network (auto-retried).
        assertEquals(DownloadErrorKind.Network, ErrorClassifier.classify(
            "WARNING: [youtube] Got error: HTTP Error 404: Not Found. Retrying fragment 3 (1/10)...\n" +
                "ERROR: [youtube] x: Unable to download webpage: <urlopen error timed out>"))
        assertEquals(DownloadErrorKind.Network, ErrorClassifier.classify(
            "WARNING: Unable to download webpage: HTTP Error 404: Not Found\nERROR: [generic] Unable to download webpage: timed out"))
    }

    @Test
    fun apiAndOutdated4xxAreNotUnavailable() {
        // A JSON/API 404 can be a site change: not final.
        assertNotEquals(DownloadErrorKind.Unavailable, ErrorClassifier.classify(
            "ERROR: [jiosaavn] x: Unable to download JSON metadata: HTTP Error 404: Not Found", fetch = true))
        assertEquals(DownloadErrorKind.ExtractorOutdated, ErrorClassifier.classify(
            "ERROR: [site] x: Unable to download webpage: HTTP Error 404: Not Found; please report this issue on  https://github.com/yt-dlp/yt-dlp/issues?q= ",
            fetch = true))
        // 400 keeps its old kind (Network via "unable to download webpage").
        assertEquals(DownloadErrorKind.Network, ErrorClassifier.classify(
            "ERROR: [youtube] x: Unable to download webpage: HTTP Error 400: Bad Request", fetch = true))
        // NeedsLogin still wins over a 404 page.
        assertEquals(DownloadErrorKind.NeedsLogin, ErrorClassifier.classify(
            "ERROR: [instagram] x: Unable to download webpage: HTTP Error 404: Not Found. login required", fetch = true))
    }
}
