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
        DownloadErrorKind.NoMedia -> NO_MEDIA_TITLE
        DownloadErrorKind.Unavailable -> unavailableTitle(site)
        DownloadErrorKind.Private -> PRIVATE_BODY
        DownloadErrorKind.Unknown -> "Something went wrong — tap for details"
    }

    fun unavailableTitle(site: String) = "Not available on $site"
    const val UNAVAILABLE_BODY = "This track was removed or is blocked in your region. Retrying won't help."
    const val PRIVATE_BODY = "This video is private."

    /** Can Retry succeed for this kind? Unavailable/Private never change, so no Retry is offered. */
    fun canRetry(kind: DownloadErrorKind?): Boolean =
        kind != DownloadErrorKind.Unavailable && kind != DownloadErrorKind.Private

    const val NETWORK_FINAL = "Connection lost — tap to retry"
    const val NO_MEDIA_TITLE = "No video or audio here"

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
        DownloadErrorKind.Unavailable, DownloadErrorKind.Private -> unavailableTitle(site)
        DownloadErrorKind.ExtractorOutdated,
        DownloadErrorKind.GeoBlocked,
        DownloadErrorKind.Unsupported,
        DownloadErrorKind.NoSpace,
        DownloadErrorKind.NoMedia -> statusLine(kind, site)
    }

    /** Format-sheet body under the title; null = none. [siteKey] is "instagram.com" etc. */
    fun sheetBody(kind: DownloadErrorKind, siteKey: String?): String? = when (kind) {
        DownloadErrorKind.NeedsLogin ->
            "This content is only visible when signed in. Sign in once — your session is encrypted and never leaves this phone."
        DownloadErrorKind.NoMedia -> "Only videos and music can be downloaded. " +
            if (siteKey == "instagram.com") "Choose a video, reel or audio post." else "Choose a link to a video or song."
        DownloadErrorKind.Unavailable -> UNAVAILABLE_BODY
        DownloadErrorKind.Private -> PRIVATE_BODY
        else -> null
    }

    const val EMPTY_ARTIST_BODY = "YouTube Music artist pages can't be downloaded as a whole. " +
        "Open one of the artist's albums or playlists and share that instead."
    const val EMPTY_PLAYLIST_BODY = "This playlist is empty or private."

    /** Sheet body when a fetched playlist has no entries (shown with the [DownloadErrorKind.NoMedia] sheet). */
    fun emptyPlaylistBody(url: String): String =
        if (app.unchuko.engine.isYoutubeMusicArtistUrl(url)) EMPTY_ARTIST_BODY else EMPTY_PLAYLIST_BODY

    /** Format-sheet primary button; null = "Not now" only. */
    fun sheetPrimary(kind: DownloadErrorKind, site: String): String? = when (kind) {
        DownloadErrorKind.NeedsLogin -> "Sign in to $site"
        DownloadErrorKind.ExtractorOutdated -> "Update & retry"
        DownloadErrorKind.Network, DownloadErrorKind.Unknown -> "Try again"
        DownloadErrorKind.NoMedia, DownloadErrorKind.Unavailable, DownloadErrorKind.Private -> "Close"
        else -> null
    }

    /** Error sheet button label; null when the design has none for this kind. */
    fun button(kind: DownloadErrorKind, site: String): String? = when (kind) {
        DownloadErrorKind.NeedsLogin -> "Sign in to $site"
        DownloadErrorKind.ExtractorOutdated -> "Update & retry"
        else -> null
    }
}
