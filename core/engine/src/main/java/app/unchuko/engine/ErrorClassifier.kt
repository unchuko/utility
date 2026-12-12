package app.unchuko.engine

enum class DownloadErrorKind {
    NeedsLogin,
    ExtractorOutdated,
    GeoBlocked,
    Unsupported,
    Network,
    NoSpace,
    /** The link has no video or audio (e.g. an Instagram photo post). Fetch only. */
    NoMedia,
    /** Removed or taken down (not a region block: that's [GeoBlocked]). Retrying won't help. */
    Unavailable,
    /** DRM-protected (Spotify, Netflix…): can never be downloaded, so no Retry. See [DrmHosts]. */
    DrmProtected,
    Unknown
}

object ErrorClassifier {
    /**
     * Classifies a yt-dlp stderr string into an error kind.
     * Patterns are checked in order as specified in the brief. [fetch] = the error came from fetching info
     * (format list), where "no video" means the post has none; during a download it means something else.
     */
    fun classify(stderr: String, fetch: Boolean = false): DownloadErrorKind {
        val lowerStderr = stderr.lowercase()

        // 1. NoSpace
        if (lowerStderr.contains("no space left on device") ||
            lowerStderr.contains("enospc")) {
            return DownloadErrorKind.NoSpace
        }

        // 1b. DRM: yt-dlp's KnownDRMIE ("[DRM] The requested site is known to use DRM protection") and
        // InfoExtractor.report_drm ("This video is DRM protected"). Final: nothing else (sign-in, update) helps.
        if (DRM.any { lowerStderr.contains(it) }) {
            return DownloadErrorKind.DrmProtected
        }

        // 2. Private video: signing in helps if the video was shared with the account.
        if (lowerStderr.contains("private video")) {
            return DownloadErrorKind.NeedsLogin
        }

        // 3. GeoBlocked: before Unavailable ("Video unavailable. … blocked it in your country").
        if (GEO.any { lowerStderr.contains(it) }) {
            return DownloadErrorKind.GeoBlocked
        }

        // 4. Unavailable: before NeedsLogin, because yt-dlp appends "Sign in…" / "--cookies" hints to these.
        // YouTube's rate limit reads "This content isn't available, try again later": not final.
        if (UNAVAILABLE.any { lowerStderr.contains(it) } && !lowerStderr.contains("try again later")) {
            return DownloadErrorKind.Unavailable
        }

        // 5. NeedsLogin
        if (lowerStderr.contains("sign in to confirm") ||
            lowerStderr.contains("login required") ||
            lowerStderr.contains("--cookies") ||
            lowerStderr.contains("this content isn't available") ||
            lowerStderr.contains("rate-limit reached or login required")) {
            return DownloadErrorKind.NeedsLogin
        }

        // 5b. An HTTP 4xx means the host answered: the page is gone (404 Tidal, 410 Gaana), not a network
        // problem. 403 stays ExtractorOutdated; 401/407 (auth), 408 (timeout) and 429 (rate limit) fall through.
        HTTP_4XX.find(lowerStderr)?.groupValues?.get(1)?.toInt()?.let { code ->
            if (code !in TRANSIENT_OR_AUTH_4XX && code != 403) return DownloadErrorKind.Unavailable
        }

        // 4. Unsupported
        if (lowerStderr.contains("unsupported url")) {
            return DownloadErrorKind.Unsupported
        }

        // 5. NoMedia (fetch only): before ExtractorOutdated, since these lines can carry "please report this issue".
        if (fetch && NO_MEDIA.any { lowerStderr.contains(it) }) {
            return DownloadErrorKind.NoMedia
        }

        // 6. ExtractorOutdated
        if (lowerStderr.contains("unable to extract") ||
            lowerStderr.contains("nsig extraction failed") ||
            lowerStderr.contains("please report this issue") ||
            lowerStderr.contains("http error 403: forbidden")) {
            return DownloadErrorKind.ExtractorOutdated
        }

        // 7. Network
        if (lowerStderr.contains("unable to download webpage") ||
            lowerStderr.contains("timed out") ||
            lowerStderr.contains("network is unreachable") ||
            lowerStderr.contains("temporary failure in name resolution")) {
            return DownloadErrorKind.Network
        }

        // 8. Unknown
        return DownloadErrorKind.Unknown
    }

    private val DRM = listOf(
        "[drm]",
        "known to use drm protection",
        "drm protected",
        "drm-protected",
    )

    private val HTTP_4XX = Regex("""http error (4\d\d)""")
    private val TRANSIENT_OR_AUTH_4XX = setOf(401, 407, 408, 429)

    private val UNAVAILABLE = listOf(
        "video unavailable",
        "this video is not available",
        "this video has been removed",
        "on copyright grounds",
    )

    private val GEO = listOf(
        "not available in your country",
        "available in your country", // "The uploader has not made this video available in your country"
        "blocked it in your country",
        "geo restrict",
    )

    private val NO_MEDIA = listOf(
        "there is no video in this post",
        "no video formats found",
        "no video could be found",
        "this post has no video",
    )
}
