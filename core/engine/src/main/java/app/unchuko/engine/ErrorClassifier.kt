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

        // 2. NeedsLogin
        if (lowerStderr.contains("sign in to confirm") ||
            lowerStderr.contains("login required") ||
            lowerStderr.contains("--cookies") ||
            lowerStderr.contains("private video") ||
            lowerStderr.contains("this content isn't available") ||
            lowerStderr.contains("rate-limit reached or login required")) {
            return DownloadErrorKind.NeedsLogin
        }

        // 3. GeoBlocked
        if (lowerStderr.contains("not available in your country") ||
            lowerStderr.contains("geo restrict")) {
            return DownloadErrorKind.GeoBlocked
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

    private val NO_MEDIA = listOf(
        "there is no video in this post",
        "no video formats found",
        "no video could be found",
        "this post has no video",
        "requested format is not available",
    )
}
