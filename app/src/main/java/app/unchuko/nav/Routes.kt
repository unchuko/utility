package app.unchuko.nav

import app.unchuko.MainActivity
import kotlinx.serialization.Serializable

// Type-safe Navigation Compose routes.

/** The single tab destination: a horizontal pager of Home, Library, Downloads, Settings (see TabPages.kt). */
@Serializable data object Tabs

// Tab identities (not NavHost destinations; pages of [Tabs], mapped by tabForRoute).
@Serializable data object Home
@Serializable data object Library
@Serializable data object Downloads
@Serializable data object Settings
@Serializable data class Player(val itemId: Long, val audioOnly: Boolean = false, val fromHidden: Boolean = false)
@Serializable data object NowPlaying
@Serializable data object Appearance
@Serializable data object SignedInSites
/** App lock, fingerprint, auto-lock, signed-in sites, cookie import (Ruling R27). */
@Serializable data object PrivacySecurity
@Serializable data object About
/** Settings → Downloads (Wi-Fi only, while charging, subtitles, advanced mode). */
@Serializable data object DownloadOptions
/** Settings → Smart presets (per-site "My usual"). */
@Serializable data object SmartPresets
/** Settings → Hidden items (needs app lock on + an unlock). */
@Serializable data object HiddenItems
/** Settings → yt-dlp (version, check for updates). */
@Serializable data object YtDlp

/** Login WebView for a site key (e.g. "instagram.com"). */
@Serializable data class Login(val domain: String)

/** Cookie import: opens the system file picker, then pops back. */
@Serializable data object ImportCookies

/** Sites the login WebView may be opened for (Ruling R21). */
val LOGIN_DOMAINS = setOf(
    "instagram.com", "facebook.com", "x.com", "tiktok.com",
    "youtube.com", "music.youtube.com", "reddit.com", "vimeo.com",
)

/**
 * Parses MainActivity.EXTRA_ROUTE ("login:<siteKey>" / "import-cookies"). MainActivity is exported, so the
 * extra is untrusted: a login domain is trimmed and must be in [LOGIN_DOMAINS], otherwise null.
 */
fun parseExternalRoute(route: String?): Any? {
    val r = route?.trim() ?: return null
    return when {
        r.startsWith(MainActivity.ROUTE_LOGIN_PREFIX) ->
            r.removePrefix(MainActivity.ROUTE_LOGIN_PREFIX).trim().takeIf { it in LOGIN_DOMAINS }?.let(::Login)
        r == MainActivity.ROUTE_IMPORT_COOKIES -> ImportCookies
        else -> null
    }
}
