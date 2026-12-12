package app.unchuko.download

import app.unchuko.engine.DownloadErrorKind
import app.unchuko.engine.DrmHosts

/** User-facing copy per error kind (Task 8 brief table). `site` is the site display name. */
object ErrorCopy {
    /** Format sheet body when the re-fetch right after a sign-in still needs sign-in. */
    const val STILL_NEEDS_SIGN_IN =
        "Still needs sign-in. Make sure you finished signing in, or this account may not have access."

    fun statusLine(kind: DownloadErrorKind, site: String): String = when (kind) {
        DownloadErrorKind.NeedsLogin -> "$site needs sign-in — tap to fix"
        DownloadErrorKind.ExtractorOutdated -> "This site changed — update yt-dlp & retry"
        DownloadErrorKind.GeoBlocked -> "Not available in your region"
        DownloadErrorKind.Unsupported -> "This link isn't supported"
        DownloadErrorKind.Network -> "Connection lost — will retry"
        DownloadErrorKind.NoSpace -> "Not enough storage"
        DownloadErrorKind.NoMedia -> NO_MEDIA_TITLE
        DownloadErrorKind.Unavailable -> unavailableTitle(site)
        DownloadErrorKind.DrmProtected -> DRM_STATUS
        DownloadErrorKind.Unknown -> "Something went wrong — tap for details"
    }

    const val DRM_STATUS = "DRM-protected — can't be downloaded"

    fun unavailableTitle(site: String) = "Not available on $site"
    const val UNAVAILABLE_BODY = "This item was removed or blocked. Retrying won't help."

    /**
     * Can Retry succeed for this kind? An unavailable (removed) item never comes back, and DRM-protected media
     * can never be downloaded, so no Retry for either.
     */
    fun canRetry(kind: DownloadErrorKind?): Boolean =
        kind != DownloadErrorKind.Unavailable && kind != DownloadErrorKind.DrmProtected

    const val NETWORK_FINAL = "Connection lost — tap for details"
    const val NO_MEDIA_TITLE = "No video or audio here"

    /** Status line once a task has failed for good (no automatic retry left). */
    fun finalStatusLine(kind: DownloadErrorKind, site: String): String =
        if (kind == DownloadErrorKind.Network) NETWORK_FINAL else statusLine(kind, site)

    /**
     * Format-sheet error title (Ruling R17). Sheet-specific: queue-row copy like "will retry" would promise
     * something the sheet doesn't do.
     */
    fun sheetTitle(kind: DownloadErrorKind, site: String, siteKey: String? = null): String = when (kind) {
        DownloadErrorKind.NeedsLogin -> "$site needs you to sign in"
        // Only name the site when the whole service is DRM (Spotify); a DRM title on YouTube is just that title.
        DownloadErrorKind.DrmProtected ->
            drmSite(siteKey, site)?.let { "${it.name} is DRM-protected" } ?: "This is DRM-protected"
        DownloadErrorKind.Network -> "Couldn't reach $site"
        DownloadErrorKind.Unknown -> "Something went wrong"
        DownloadErrorKind.Unavailable -> unavailableTitle(site)
        DownloadErrorKind.ExtractorOutdated,
        DownloadErrorKind.GeoBlocked,
        DownloadErrorKind.Unsupported,
        DownloadErrorKind.NoSpace,
        DownloadErrorKind.NoMedia -> statusLine(kind, site)
    }

    /** Format-sheet body under the title; null = none. [siteKey] is "instagram.com" etc. */
    fun sheetBody(kind: DownloadErrorKind, siteKey: String?, site: String? = null): String? = when (kind) {
        DownloadErrorKind.NeedsLogin ->
            "This content is only visible when signed in. Sign in once — your session is encrypted and never leaves this phone."
        DownloadErrorKind.NoMedia -> "Only videos and music can be downloaded. " +
            if (siteKey == "instagram.com") "Choose a video, reel or audio post." else "Choose a link to a video or song."
        DownloadErrorKind.Unavailable -> UNAVAILABLE_BODY
        DownloadErrorKind.DrmProtected -> when (drmSite(siteKey, site)?.music) {
            true -> "Its songs can't be downloaded."
            false -> "Its videos can't be downloaded."
            null -> "DRM-protected media can't be downloaded."
        }
        else -> null
    }

    /**
     * The DRM service for the copy: by site key, else by the display name the sheet already resolved from the
     * full URL (Prime Video on `amazon.<tld>/gp/video`, whose key is just "amazon.com").
     */
    private fun drmSite(siteKey: String?, site: String?) = DrmHosts.forHost(siteKey.orEmpty()) ?: DrmHosts.named(site)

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
        DownloadErrorKind.NoMedia, DownloadErrorKind.Unavailable, DownloadErrorKind.DrmProtected -> "Close"
        else -> null
    }

    /** Error sheet button label; null when the design has none for this kind. */
    fun button(kind: DownloadErrorKind, site: String): String? = when (kind) {
        DownloadErrorKind.NeedsLogin -> "Sign in to $site"
        DownloadErrorKind.ExtractorOutdated -> "Update & retry"
        else -> null
    }
}
