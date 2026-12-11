package app.unchuko.nav

import app.unchuko.MainActivity
import app.unchuko.engine.extractFirstUrl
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

/**
 * Login WebView for a site key (e.g. "instagram.com"). After a successful sign-in ([app.unchuko.login.SignInFollowUp]):
 * [resumeUrl] reopens the format sheet for that link (sign-in from the share sheet); a [retryTaskId] > 0 retries that
 * failed download (sign-in from a Downloads row). Both are route args, so they survive recreation and process death.
 */
@Serializable data class Login(val domain: String, val resumeUrl: String? = null, val retryTaskId: Long = 0L)

/** Cookie import: opens the system file picker, then pops back. */
@Serializable data object ImportCookies

/** Sites the login WebView may be opened for (Ruling R21). */
val LOGIN_DOMAINS = setOf(
    "instagram.com", "facebook.com", "x.com", "tiktok.com",
    "youtube.com", "music.youtube.com", "reddit.com", "vimeo.com",
)

/** Longest link a sign-in may resume (longer extras are dropped, not truncated). */
const val MAX_RESUME_URL = 4096

/**
 * Parses MainActivity.EXTRA_ROUTE ("login:<siteKey>" / "import-cookies"). MainActivity is exported, so the
 * extra is untrusted: a login domain is trimmed and must be in [LOGIN_DOMAINS], otherwise null.
 * [resumeUrl] (MainActivity.EXTRA_RESUME_URL, login only) is kept only if it is a single http(s) link
 * ([sanitizeResumeUrl]); anything else is dropped and the sign-in simply doesn't resume.
 */
fun parseExternalRoute(route: String?, resumeUrl: String? = null): Any? {
    val r = route?.trim() ?: return null
    return when {
        r.startsWith(MainActivity.ROUTE_LOGIN_PREFIX) ->
            r.removePrefix(MainActivity.ROUTE_LOGIN_PREFIX).trim().takeIf { it in LOGIN_DOMAINS }
                ?.let { Login(it, resumeUrl = sanitizeResumeUrl(resumeUrl)) }
        r == MainActivity.ROUTE_IMPORT_COOKIES -> ImportCookies
        else -> null
    }
}

/** [raw] trimmed if it is exactly one http(s) link of at most [MAX_RESUME_URL] chars, else null. */
fun sanitizeResumeUrl(raw: String?): String? {
    val t = raw?.trim()?.takeIf { it.isNotEmpty() && it.length <= MAX_RESUME_URL } ?: return null
    return t.takeIf { extractFirstUrl(it) == it }
}
