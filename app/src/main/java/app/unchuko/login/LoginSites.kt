package app.unchuko.login

import app.unchuko.engine.siteDisplayName
import app.unchuko.nav.LOGIN_DOMAINS

/**
 * A site the login WebView may open. [hosts] are the registrable domains the WebView may navigate to
 * (the site plus the CDN / login hosts it uses); a host matches a domain `d` if it is `d` or ends in `.d`.
 */
data class LoginSite(val domain: String, val label: String, val startUrl: String, val hosts: Set<String>)

private val GOOGLE_LOGIN = setOf("youtube.com", "google.com", "gstatic.com")

private val SITES: Map<String, Pair<String, Set<String>>> = mapOf(
    "instagram.com" to ("https://www.instagram.com/accounts/login/" to
        setOf("instagram.com", "cdninstagram.com", "facebook.com", "fbcdn.net")),
    "facebook.com" to ("https://www.facebook.com/login/" to setOf("facebook.com", "fbcdn.net", "fb.com")),
    "x.com" to ("https://x.com/i/flow/login" to setOf("x.com", "twitter.com", "twimg.com")),
    "tiktok.com" to ("https://www.tiktok.com/login" to setOf("tiktok.com", "tiktokv.com")),
    "youtube.com" to (
        "https://accounts.google.com/ServiceLogin?service=youtube&continue=https%3A%2F%2Fwww.youtube.com%2F" to
            GOOGLE_LOGIN),
    "music.youtube.com" to (
        "https://accounts.google.com/ServiceLogin?service=youtube&continue=https%3A%2F%2Fmusic.youtube.com%2F" to
            GOOGLE_LOGIN),
    // Not in the brief's host list (added by Ruling R21): each site's own domain plus its static CDN.
    "reddit.com" to ("https://www.reddit.com/login/" to setOf("reddit.com", "redditstatic.com", "redditmedia.com")),
    "vimeo.com" to ("https://vimeo.com/log_in" to setOf("vimeo.com", "vimeocdn.com")),
)

/** The login site for a route domain, or null if it is not one of [LOGIN_DOMAINS] (defence in depth). */
fun loginSiteFor(domain: String): LoginSite? {
    if (domain !in LOGIN_DOMAINS) return null
    val (start, hosts) = SITES[domain] ?: return null
    return LoginSite(domain, siteDisplayName(domain), start, hosts)
}

/** Whether the login WebView for [domain] may navigate to [host]; anything else goes to the system browser. */
fun isAllowedHost(domain: String, host: String?): Boolean {
    val site = loginSiteFor(domain) ?: return false
    val h = host?.trim()?.lowercase()?.removeSuffix(".")
    if (h.isNullOrEmpty()) return false
    return site.hosts.any { d -> h == d || h.endsWith(".$d") }
}

/**
 * Main-frame guard for shouldInterceptRequest: POST form submissions (and anything else that skips
 * shouldOverrideUrlLoading) must not load a top-level page off the site's list or over anything but https.
 * Sub-frames and sub-resources are not judged here.
 */
fun blocksMainFrame(domain: String, scheme: String?, host: String?, isForMainFrame: Boolean): Boolean {
    if (!isForMainFrame) return false
    return !(scheme.equals("https", ignoreCase = true) && isAllowedHost(domain, host))
}
