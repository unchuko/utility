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
        "jiosaavn.com" -> "JioSaavn"
        "soundcloud.com" -> "SoundCloud"
        else -> DrmHosts.forHost(key)?.name ?: run {
            // Capitalize first letter
            if (key.isNotEmpty()) {
                key[0].uppercase() + key.substring(1)
            } else {
                key
            }
        }
    }
}

/** A DRM-protected service: [name] for copy ("Spotify"), [music] = songs (else videos). */
data class DrmSite(val name: String, val music: Boolean)

/**
 * The one list of services whose media is DRM-protected, checked before yt-dlp runs (no fetch, instant error).
 * Per-host yt-dlp results (2025.11 and 2026.12): Spotify, Deezer, Amazon Music, Prime Video, Disney+, Hulu, Max,
 * Peacock, Paramount+, Apple TV are yt-dlp's own KnownDRM list; Apple Music and JioCinema are "Unsupported URL";
 * Tidal is a 404; Netflix title pages "succeed" with the page's background trailers. Hotstar, Zee5 and SonyLIV
 * are left out on purpose: their free titles download (with sign-in), so yt-dlp's own message decides there.
 *
 * Matching is by host label suffix (`open.spotify.com` matches `spotify.com`; `notspotify.com` does not):
 * one hash lookup per label, so constant time for any real host.
 */
object DrmHosts {
    private const val AMAZON = "amazon"

    private val HOSTS: Map<String, DrmSite> = buildMap {
        fun music(name: String, vararg hosts: String) = hosts.forEach { put(it, DrmSite(name, music = true)) }
        fun video(name: String, vararg hosts: String) = hosts.forEach { put(it, DrmSite(name, music = false)) }
        music("Spotify", "spotify.com", "spotify.link", "spoti.fi")
        music("Deezer", "deezer.com", "deezer.page.link")
        // Not itunes.apple.com: its legacy podcast links download fine.
        music("Apple Music", "music.apple.com")
        music("Tidal", "tidal.com")
        video("Apple TV", "tv.apple.com")
        video("Netflix", "netflix.com")
        video("Prime Video", "primevideo.com")
        video("Disney+", "disneyplus.com")
        video("Hulu", "hulu.com")
        video("Max", "max.com", "hbomax.com")
        video("Peacock", "peacocktv.com")
        video("Paramount+", "paramountplus.com")
        video("JioCinema", "jiocinema.com")
    }

    private val AMAZON_MUSIC = DrmSite("Amazon Music", music = true)
    private val PRIME_VIDEO = DrmSite("Prime Video", music = false)

    /** The DRM service with this display [name] ("Prime Video"), or null. For copy where only the name is known. */
    fun named(name: String?): DrmSite? =
        if (name == null) null else (HOSTS.values.asSequence() + AMAZON_MUSIC + PRIME_VIDEO).firstOrNull { it.name == name }

    /** The DRM service [url] belongs to, or null. Pure and cheap: safe on the main thread. */
    fun match(url: String): DrmSite? {
        val uri = try {
            URI(url.trim())
        } catch (e: Exception) {
            return null
        }
        val host = uri.host ?: return null
        return forHost(host, uri.rawPath.orEmpty())
    }

    /**
     * [host] is a bare host or a [siteKey]. [path] tells Amazon's Prime Video pages (`amazon.<tld>/gp/video/…`)
     * from its shop; without a path only `music.amazon.<tld>` matches there.
     */
    fun forHost(host: String, path: String = ""): DrmSite? {
        val h = host.lowercase().trimEnd('.')
        var suffix = h
        while (true) {
            HOSTS[suffix]?.let { return it }
            val dot = suffix.indexOf('.')
            if (dot < 0) break
            suffix = suffix.substring(dot + 1)
        }
        return amazon(h, path)
    }

    /** `music.amazon.com`, `music.amazon.co.uk` …; `amazon.in/gp/video/…`, `www.amazon.de/-/en/gp/video/…`. */
    private fun amazon(host: String, path: String): DrmSite? {
        val labels = host.split('.')
        val i = labels.indexOf(AMAZON)
        // amazon.<tld> or amazon.co.uk / amazon.com.au: never amazon.<anything>.com.
        val tld = labels.drop(i + 1)
        val shopTld = when (tld.size) {
            1 -> true
            2 -> tld[0] == "co" || tld[0] == "com"
            else -> false
        }
        if (i < 0 || !shopTld) return null
        if (labels.getOrNull(i - 1) == "music") return AMAZON_MUSIC
        if (i <= 1 && (path.startsWith("/gp/video") || path.contains("/gp/video/"))) return PRIME_VIDEO
        return null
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

// --- Same-media matching ("already in your library") ---

private val YOUTUBE_VIDEO_ID = Regex("^[A-Za-z0-9_-]{11}$")
private val YOUTUBE_ID_PATHS = listOf("/shorts/", "/live/", "/embed/", "/v/")

/** Host lowercased, with a leading www. and m. dropped ("www.m.x.com" never happens; one of each at most). */
private fun bareHost(uri: URI): String? =
    uri.host?.lowercase()?.removePrefix("www.")?.removePrefix("m.")

/**
 * The YouTube video id of [url], the same on youtube.com, music.youtube.com, m.youtube.com and youtu.be:
 * `watch?v=ID`, `youtu.be/ID`, `/shorts/ID`, `/live/ID`, `/embed/ID`. null for other sites, playlists,
 * channels and unparsable text.
 */
fun youtubeVideoId(url: String): String? {
    val uri = try {
        URI(url.trim())
    } catch (e: Exception) {
        return null
    }
    val host = bareHost(uri) ?: return null
    val path = uri.rawPath.orEmpty()
    val id = when {
        host == "youtu.be" -> path.removePrefix("/").substringBefore('/')
        host == "youtube.com" || host.endsWith(".youtube.com") || host == "youtube-nocookie.com" ->
            uri.rawQuery?.split('&')?.firstOrNull { it.startsWith("v=") }?.removePrefix("v=")
                ?: YOUTUBE_ID_PATHS.firstOrNull { path.startsWith(it) }?.let { path.removePrefix(it).substringBefore('/') }
        else -> null
    }
    return id?.takeIf { YOUTUBE_VIDEO_ID.matches(it) }
}

/**
 * Short-link and alternate hosts → their site's group, in one table. A share is stored under the host it was
 * shared with (vm.tiktok.com), a later share of the same video may be canonical (tiktok.com). Only hosts whose
 * links keep the media id or redirect to the same page; t.co (any URL) is left out.
 */
private val HOST_GROUPS = mapOf(
    "youtu.be" to "youtube",
    "youtube.com" to "youtube",
    "youtube-nocookie.com" to "youtube",
    "vm.tiktok.com" to "tiktok.com",
    "vt.tiktok.com" to "tiktok.com",
    "instagr.am" to "instagram.com",
    "redd.it" to "reddit.com",
    "old.reddit.com" to "reddit.com",
    "new.reddit.com" to "reddit.com",
    "fb.watch" to "facebook.com",
    "fb.com" to "facebook.com",
    "web.facebook.com" to "facebook.com",
    "twitter.com" to "x.com",
    "mobile.twitter.com" to "x.com",
    "on.soundcloud.com" to "soundcloud.com",
)

/**
 * The site part of a "same media" key: every YouTube host (youtube.com, music.youtube.com, youtu.be) is
 * "youtube", because a video and its YouTube Music track share one id; short hosts join their site
 * ([HOST_GROUPS]). Other site keys stay as they are.
 */
fun mediaSiteGroup(siteKey: String): String {
    val key = siteKey.lowercase().removePrefix("www.").removePrefix("m.")
    HOST_GROUPS[key]?.let { return it }
    return if (key.endsWith(".youtube.com")) "youtube" else key
}

/** Site groups whose ids and page URLs name one media each. Elsewhere (generic pages) a match needs both. */
private val KNOWN_MEDIA_GROUPS = setOf(
    "youtube", "tiktok.com", "instagram.com", "facebook.com", "x.com", "reddit.com", "vimeo.com",
    "dailymotion.com", "twitch.tv", "soundcloud.com", "bandcamp.com", "jiosaavn.com", "audiomack.com",
)

/** Is [group] (a [mediaSiteGroup]) a known media site? `artist.bandcamp.com` counts as bandcamp.com. */
fun isKnownMediaGroup(group: String): Boolean =
    group in KNOWN_MEDIA_GROUPS || KNOWN_MEDIA_GROUPS.any { group.endsWith(".$it") }

/** Share/tracking query params that never change which media a link opens (plus any `utm_*`). */
private val TRACKING_PARAMS = setOf("si", "feature", "pp", "fbclid", "gclid", "igsh", "igshid")

/**
 * [url] reduced for "is this the same link" checks when there is no media id: no scheme or fragment, host
 * lowercased without www. / m. / music., no trailing slash, tracking params ([TRACKING_PARAMS], utm_*) dropped
 * and the rest sorted. null when [url] has no host.
 */
fun normalizedMediaUrl(url: String): String? {
    val uri = try {
        URI(url.trim())
    } catch (e: Exception) {
        return null
    }
    val host = bareHost(uri)?.removePrefix("music.") ?: return null
    val path = uri.rawPath.orEmpty().trimEnd('/')
    val params = uri.rawQuery.orEmpty().split('&')
        .filter { it.isNotEmpty() }
        .filterNot { p -> p.substringBefore('=').lowercase().let { it in TRACKING_PARAMS || it.startsWith("utm_") } }
        .sorted()
    return host + path + if (params.isEmpty()) "" else params.joinToString("&", prefix = "?")
}

/** Sites whose links are music (tracks, albums): copy says "songs" and a playlist's Best is audio-sized. */
private val MUSIC_SITES = setOf("music.youtube.com", "soundcloud.com", "bandcamp.com", "jiosaavn.com", "audiomack.com")

/** Is [siteKey] a music site ([MUSIC_SITES], subdomains included: `artist.bandcamp.com`)? */
fun isMusicSite(siteKey: String?): Boolean {
    val key = siteKey?.lowercase() ?: return false
    return MUSIC_SITES.any { key == it || key.endsWith(".$it") }
}
