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

    @Test
    fun youtubeVideoIdIsTheSameOnYoutubeMusicAndShortLinks() {
        val id = "dQw4w9WgXcQ"
        listOf(
            "https://www.youtube.com/watch?v=$id",
            "https://youtube.com/watch?feature=share&v=$id&list=PL1",
            "https://m.youtube.com/watch?v=$id",
            "https://music.youtube.com/watch?v=$id&si=abc",
            "https://youtu.be/$id",
            "https://youtu.be/$id?si=XyZ&t=3",
            "https://www.youtu.be/$id",
            "https://www.youtube.com/shorts/$id",
            "https://www.youtube.com/live/$id?feature=share",
            "https://www.youtube.com/embed/$id",
        ).forEach { assertEquals(it, id, youtubeVideoId(it)) }
    }

    @Test
    fun youtubeVideoIdRejectsOtherSitesAndNonVideoPages() {
        listOf(
            "https://www.youtube.com/playlist?list=PL1",
            "https://www.youtube.com/@someone",
            "https://youtu.be/",
            "https://vimeo.com/watch?v=dQw4w9WgXcQ",
            "https://example.com/youtu.be/dQw4w9WgXcQ",
            "not a url",
        ).forEach { assertNull(it, youtubeVideoId(it)) }
    }

    @Test
    fun mediaSiteGroupJoinsEveryYoutubeHost() {
        assertEquals("youtube", mediaSiteGroup("youtube.com"))
        assertEquals("youtube", mediaSiteGroup("music.youtube.com"))
        assertEquals("youtube", mediaSiteGroup("youtu.be"))
        assertEquals("youtube", mediaSiteGroup(siteKey("https://youtu.be/x")))
        assertEquals("vimeo.com", mediaSiteGroup("vimeo.com"))
        assertEquals("soundcloud.com", mediaSiteGroup("SoundCloud.com"))
    }

    @Test
    fun normalizedMediaUrlDropsHostPrefixesAndTrackingParams() {
        val expected = "soundcloud.com/artist/track"
        listOf(
            "https://soundcloud.com/artist/track",
            "http://www.SoundCloud.com/artist/track/",
            "https://m.soundcloud.com/artist/track?si=abc&utm_source=clipboard&utm_medium=text",
            "https://soundcloud.com/artist/track?feature=share&pp=x#t=10",
        ).forEach { assertEquals(it, expected, normalizedMediaUrl(it)) }
        assertEquals("youtube.com/watch?v=abc", normalizedMediaUrl("https://music.youtube.com/watch?v=abc&si=1"))
        // Remaining params are kept, in a stable order: they can name the media.
        assertEquals("vimeo.com/1?a=1&b=2", normalizedMediaUrl("https://vimeo.com/1?b=2&fbclid=z&a=1"))
        assertNull(normalizedMediaUrl("not a url"))
    }

    @Test
    fun musicSites() {
        listOf("music.youtube.com", "soundcloud.com", "on.soundcloud.com", "bandcamp.com", "artist.bandcamp.com", "jiosaavn.com", "audiomack.com")
            .forEach { assertTrue(it, isMusicSite(it)) }
        listOf("youtube.com", "vimeo.com", "notbandcamp.com", "", null).forEach { assertFalse("$it", isMusicSite(it)) }
        assertTrue(isMusicSite(siteKey("https://www.soundcloud.com/a/sets/b")))
    }

    @Test
    fun shortHostsJoinTheirSiteGroup() {
        mapOf(
            "https://vm.tiktok.com/ZMabc/" to "tiktok.com",
            "https://vt.tiktok.com/ZSabc/" to "tiktok.com",
            "https://www.tiktok.com/@a/video/1" to "tiktok.com",
            "https://instagr.am/p/x" to "instagram.com",
            "https://www.instagram.com/p/x" to "instagram.com",
            "https://redd.it/abc" to "reddit.com",
            "https://old.reddit.com/r/a/comments/abc" to "reddit.com",
            "https://fb.watch/abc" to "facebook.com",
            "https://twitter.com/a/status/1" to "x.com",
            "https://on.soundcloud.com/abc" to "soundcloud.com",
            "https://youtu.be/abc" to "youtube",
        ).forEach { (url, group) -> assertEquals(url, group, mediaSiteGroup(siteKey(url))) }
        assertEquals("tiktok.com", mediaSiteGroup("vm.tiktok.com"))
        assertEquals("t.co", mediaSiteGroup("t.co")) // any URL: not aliased
    }

    @Test
    fun knownMediaGroups() {
        listOf("youtube", "tiktok.com", "soundcloud.com", "artist.bandcamp.com", "vimeo.com").forEach { assertTrue(it, isKnownMediaGroup(it)) }
        listOf("example.com", "myblog.net", "notvimeo.com").forEach { assertFalse(it, isKnownMediaGroup(it)) }
    }
}
