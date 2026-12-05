package app.unchuko.engine

import org.junit.Test
import org.junit.Assert.*

class UrlsTest {
    @Test
    fun extractsUrlFromSurroundingText() =
        assertEquals("https://youtu.be/abc", extractFirstUrl("Check this out https://youtu.be/abc 🔥"))

    @Test
    fun stripsTrailingPunctuation() =
        assertEquals("https://x.com/a/status/1", extractFirstUrl("(see https://x.com/a/status/1)."))

    @Test
    fun noUrlReturnsNull() =
        assertNull(extractFirstUrl("hello"))

    @Test
    fun siteKeys() {
        assertEquals("youtube.com", siteKey("https://youtu.be/abc"))
        assertEquals("instagram.com", siteKey("https://www.instagram.com/reel/x"))
        assertEquals("facebook.com", siteKey("https://m.facebook.com/watch?v=1"))
    }

    @Test
    fun displayNames() {
        assertEquals("YouTube Music", siteDisplayName("music.youtube.com"))
        assertEquals("Example.org", siteDisplayName("example.org"))
    }

    @Test
    fun twitterMapsToX() {
        assertEquals("x.com", siteKey("https://twitter.com/a/status/1"))
        assertEquals("x.com", siteKey("https://www.twitter.com/a/status/1"))
        assertEquals("x.com", siteKey("https://mobile.twitter.com/a/status/1"))
        assertEquals("x.com", siteKey("https://x.com/a/status/1"))
    }

    @Test
    fun musicYoutubeFallsBackToYoutubeCookies() {
        val vault = setOf("youtube.com", "instagram.com")
        assertEquals("youtube.com", siteKey("https://music.youtube.com/watch?v=1").let { cookieDomainFor(it, vault) })
        assertEquals("youtube.com", cookieDomainFor("youtube.com", vault))
        assertEquals("music.youtube.com", cookieDomainFor("music.youtube.com", vault + "music.youtube.com"))
        assertEquals(null, cookieDomainFor("vimeo.com", vault))
        assertEquals(null, cookieDomainFor("a.co.uk", setOf("uk")))
        assertEquals(null, cookieDomainFor("x.com", setOf("com")))
    }

    @Test
    fun youtubeMusicArtistPagesAreArtists() {
        listOf(
            "https://music.youtube.com/channel/UCeBxx7m7yrwSyvpVpKcMI8w",
            "https://music.youtube.com/channel/UCeBxx7m7yrwSyvpVpKcMI8w?si=abc",
            "https://music.youtube.com/browse/UCeBxx7m7yrwSyvpVpKcMI8w",
        ).forEach { assertTrue(it, isYoutubeMusicArtistUrl(it)) }
    }

    @Test
    fun otherChannelsProfilesAndPlaylistsAreNotArtists() {
        listOf(
            "https://www.youtube.com/@daftpunk",
            "https://www.youtube.com/channel/UCeBxx7m7yrwSyvpVpKcMI8w",
            "https://www.youtube.com/c/DaftPunk",
            "https://www.tiktok.com/@user",
            "https://www.reddit.com/user/x",
            "https://www.dailymotion.com/user/x",
            "https://music.youtube.com/playlist?list=OLAK5uy_kV3x4q9b1ZQmTnQ0r8tH2wL7cY6pJdE4s",
            "https://music.youtube.com/browse/MPREb_abc",
            "https://www.youtube.com/playlist?list=PLFgquLnL59alCl_2TQvOiD5Vgm1hCaGSI",
            "https://soundcloud.com/a/sets/s",
            "not a url",
        ).forEach { assertFalse(it, isYoutubeMusicArtistUrl(it)) }
    }
}
