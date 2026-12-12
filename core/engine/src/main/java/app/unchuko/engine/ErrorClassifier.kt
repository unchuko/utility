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

        // yt-dlp's own error lines ("ERROR: …"). WARNING lines don't decide final kinds: YouTube warns
        // "Some tv client https formats have been skipped as they are DRM protected" on ordinary videos, and
        // retried fragments / subtitles / thumbnails warn "HTTP Error 404" before an unrelated final error.
        val errorLines = lowerStderr.lineSequence().map { it.trim() }.filter { it.startsWith("error:") }.toList()

        // 1b. DRM, from the ERROR line only (texts from the bundled yt-dlp 2025.11.12 source):
        // KnownDRMIE "ERROR: [DRM] The requested site is known to use DRM protection. …" and
        // InfoExtractor.report_drm / YoutubeDL "ERROR: [site] id: This video is DRM protected".
        // Final: nothing else (sign-in, update) helps.
        if (errorLines.any { line -> DRM.any { line.contains(it) } }) {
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

        // 5b. The page itself answered 404/410 (Tidal, Gaana): it's gone, not a network problem. Only the final
        // ERROR line, only the webpage (a JSON/API 404 can be a site change: update helps), and never when
        // yt-dlp hints at an extractor problem. Other 4xx (400, 401, 429…) keep their old kinds.
        val finalError = errorLines.lastOrNull()
        if (finalError != null && PAGE_GONE.containsMatchIn(finalError) && OUTDATED_HINTS.none { lowerStderr.contains(it) }) {
            return DownloadErrorKind.Unavailable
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
        "error: [drm]",
        "known to use drm protection",
        "this video is drm protected",
    )

    private val PAGE_GONE = Regex("""unable to download webpage: http error (404|410)\b""")
    private val OUTDATED_HINTS = listOf("please report this issue", "unable to extract", "nsig extraction failed")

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
