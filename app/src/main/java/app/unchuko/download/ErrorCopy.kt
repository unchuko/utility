package app.unchuko.download

import app.unchuko.engine.DownloadErrorKind

/** User-facing copy per error kind (Task 8 brief table). `site` is the site display name. */
object ErrorCopy {
    fun statusLine(kind: DownloadErrorKind, site: String): String = when (kind) {
        DownloadErrorKind.NeedsLogin -> "$site needs sign-in — tap to fix"
        DownloadErrorKind.ExtractorOutdated -> "This site changed — update yt-dlp & retry"
        DownloadErrorKind.GeoBlocked -> "Not available in your region"
        DownloadErrorKind.Unsupported -> "This link isn't supported"
        DownloadErrorKind.Network -> "Connection lost — will retry"
        DownloadErrorKind.NoSpace -> "Not enough storage"
        DownloadErrorKind.Unknown -> "Something went wrong — tap for details"
    }

    const val NETWORK_FINAL = "Connection lost — tap to retry"

    /** Status line once a task has failed for good (no automatic retry left). */
    fun finalStatusLine(kind: DownloadErrorKind, site: String): String =
        if (kind == DownloadErrorKind.Network) NETWORK_FINAL else statusLine(kind, site)

    /**
     * Format-sheet error title (Ruling R17). Sheet-specific: queue-row copy like "will retry" would promise
     * something the sheet doesn't do.
     */
    fun sheetTitle(kind: DownloadErrorKind, site: String): String = when (kind) {
        DownloadErrorKind.NeedsLogin -> "$site needs you to sign in"
        DownloadErrorKind.Network -> "Couldn't reach $site"
        DownloadErrorKind.Unknown -> "Something went wrong"
        DownloadErrorKind.ExtractorOutdated,
        DownloadErrorKind.GeoBlocked,
        DownloadErrorKind.Unsupported,
        DownloadErrorKind.NoSpace -> statusLine(kind, site)
    }

    /** Format-sheet primary button; null = "Not now" only. */
    fun sheetPrimary(kind: DownloadErrorKind, site: String): String? = when (kind) {
        DownloadErrorKind.NeedsLogin -> "Sign in to $site"
        DownloadErrorKind.ExtractorOutdated -> "Update & retry"
        DownloadErrorKind.Network, DownloadErrorKind.Unknown -> "Try again"
        else -> null
    }

    /** Error sheet button label; null when the design has none for this kind. */
    fun button(kind: DownloadErrorKind, site: String): String? = when (kind) {
        DownloadErrorKind.NeedsLogin -> "Sign in to $site"
        DownloadErrorKind.ExtractorOutdated -> "Update & retry"
        else -> null
    }
}
