package app.unchuko.engine

import java.net.URI

/**
 * Extracts the first URL from text, with trailing punctuation stripped.
 *
 * @param text Input text that may contain a URL
 * @return The first https?:// URL found with trailing `)].,!?'"»` removed, or null if no URL found
 */
fun extractFirstUrl(text: String): String? {
    // Find first https?://\S+ pattern
    val urlRegex = Regex("https?://\\S+")
    val match = urlRegex.find(text) ?: return null

    var url = match.value
    // Strip trailing punctuation: )].,!?'"»
    while (url.isNotEmpty() && url.last() in ")].,'!?\"»") {
        url = url.dropLast(1)
    }
    return url
}

/**
 * Extracts the site key (domain name) from a URL for use by presets and folders.
 *
 * @param url The URL to extract the site key from
 * @return The host lowercased with www./m. prefix stripped. Special mappings applied:
 *         youtu.be -> youtube.com, music.youtube.com -> music.youtube.com, fb.watch -> facebook.com
 *         For unparsable URLs, returns the input lowercased and trimmed.
 */
fun siteKey(url: String): String {
    return try {
        val uri = URI(url)
        var host = uri.host ?: return url.lowercase().trim()
        host = host.lowercase()

        // Strip leading www. and m.
        host = when {
            host.startsWith("www.") -> host.substring(4)
            host.startsWith("m.") -> host.substring(2)
            else -> host
        }

        // Apply special mappings
        when (host) {
            "youtu.be" -> "youtube.com"
            "fb.watch" -> "facebook.com"
            "twitter.com", "mobile.twitter.com" -> "x.com"
            else -> host
        }
    } catch (e: Exception) {
        url.lowercase().trim()
    }
}

/**
 * The vault domain whose cookies apply to [siteKey]: the exact key if stored, else the nearest parent
 * domain in [vaultDomains] (`music.youtube.com` → `youtube.com`); never below two labels. null = none.
 */
fun cookieDomainFor(siteKey: String, vaultDomains: Set<String>): String? {
    var host = siteKey
    while (host.count { it == '.' } >= 1) {
        if (host in vaultDomains) return host
        host = host.substringAfter('.')
    }
    return null
}

/**
 * Returns the display name for a site key.
 *
 * @param key The site key (domain name)
 * @return A human-readable display name. Special mappings for known sites,
 *         otherwise the key with the first letter capitalized.
 */
fun siteDisplayName(key: String): String {
    return when (key) {
        "youtube.com" -> "YouTube"
        "music.youtube.com" -> "YouTube Music"
        "instagram.com" -> "Instagram"
        "facebook.com" -> "Facebook"
        "x.com" -> "X"
        "twitter.com" -> "X"
        "tiktok.com" -> "TikTok"
        "reddit.com" -> "Reddit"
        "vimeo.com" -> "Vimeo"
        else -> {
            // Capitalize first letter
            if (key.isNotEmpty()) {
                key[0].uppercase() + key.substring(1)
            } else {
                key
            }
        }
    }
}

/**
 * Is [url] a YouTube Music artist page (`music.youtube.com/channel/UC…` or `/browse/UC…`)? yt-dlp redirects
 * these to the plain channel's videos tab, which "Topic" channels don't have, so they come back empty.
 * Plain youtube.com channels and other sites' profiles are not artist pages: they normally list.
 */
fun isYoutubeMusicArtistUrl(url: String): Boolean {
    val uri = try {
        URI(url.trim())
    } catch (e: Exception) {
        return false
    }
    if (uri.host?.lowercase() != "music.youtube.com") return false
    val path = uri.path ?: return false
    // /browse/ also holds albums (MPREb_…); only channel ids (UC…) are artists.
    return path.startsWith("/channel/") || path.startsWith("/browse/UC")
}
