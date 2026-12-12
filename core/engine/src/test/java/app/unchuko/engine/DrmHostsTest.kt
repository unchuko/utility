package app.unchuko.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DrmHostsTest {
    private fun name(url: String) = DrmHosts.match(url)?.name

    @Test
    fun knownDrmLinksMatch() {
        assertEquals("Spotify", name("https://open.spotify.com/track/3ozViqdm0ifg6K11IFujNS?si=abc"))
        assertEquals("Spotify", name("https://open.spotify.com/album/1"))
        assertEquals("Spotify", name("https://spotify.link/AbCd"))
        assertEquals("Deezer", name("https://www.deezer.com/en/track/1"))
        assertEquals("Apple Music", name("https://music.apple.com/in/album/x/1?i=2"))
        assertEquals("Tidal", name("https://tidal.com/browse/track/1"))
        assertEquals("Tidal", name("https://listen.tidal.com/track/1"))
        assertEquals("Amazon Music", name("https://music.amazon.com/albums/B0"))
        assertEquals("Amazon Music", name("https://music.amazon.co.uk/albums/B0"))
        assertEquals("Amazon Music", name("https://music.amazon.in/albums/B0"))
        assertEquals("Prime Video", name("https://www.primevideo.com/detail/0ABC"))
        assertEquals("Prime Video", name("https://www.amazon.com/gp/video/detail/B0"))
        assertEquals("Prime Video", name("https://www.amazon.de/-/en/gp/video/detail/B0"))
        assertEquals("Netflix", name("https://www.netflix.com/title/80057281"))
        assertEquals("Netflix", name("https://netflix.com/in/title/80057281"))
        assertEquals("Disney+", name("https://www.disneyplus.com/movies/x/1"))
        assertEquals("JioCinema", name("https://www.jiocinema.com/movies/x/1"))
        assertEquals("Apple TV", name("https://tv.apple.com/us/show/x/1"))
        assertEquals("Spotify", name("HTTPS://OPEN.SPOTIFY.COM/track/1"))
    }

    @Test
    fun musicVersusVideo() {
        assertEquals(true, DrmHosts.match("https://open.spotify.com/track/1")?.music)
        assertEquals(true, DrmHosts.match("https://music.amazon.com/albums/1")?.music)
        assertEquals(false, DrmHosts.match("https://www.netflix.com/title/1")?.music)
        assertEquals(false, DrmHosts.match("https://www.amazon.com/gp/video/detail/1")?.music)
    }

    @Test
    fun downloadableAndLookAlikeHostsDoNotMatch() {
        listOf(
            "https://music.youtube.com/watch?v=abc",
            "https://www.youtube.com/watch?v=abc",
            "https://www.jiosaavn.com/song/leja-re/OQsEfQFVUXk",
            "https://soundcloud.com/a/b",
            "https://notspotify.com/track/1",
            "https://spotify.com.evil.example/track/1",
            "https://open-spotify.com/track/1",
            "https://mynetflix.com/title/1",
            "https://www.apple.com/music/",
            "https://itunes.apple.com/us/podcast/x/id123?i=456",
            "https://www.amazon.com/dp/B0",
            "https://music.amazon.evil.com/albums/1",
            "https://www.hotstar.com/in/movies/x/1",
            "https://example.com/?u=https://open.spotify.com/track/1",
            "not a url",
            "",
        ).forEach { assertNull(it, DrmHosts.match(it)) }
    }

    @Test
    fun siteKeysGetFriendlyNames() {
        assertEquals("Spotify", siteDisplayName(siteKey("https://open.spotify.com/track/1")))
        assertEquals("Apple Music", siteDisplayName("music.apple.com"))
        assertEquals("Amazon Music", siteDisplayName("music.amazon.com"))
        assertEquals("Tidal", siteDisplayName("listen.tidal.com"))
        assertEquals("Netflix", siteDisplayName("netflix.com"))
        assertEquals("JioSaavn", siteDisplayName("jiosaavn.com"))
        assertEquals("Amazon.com", siteDisplayName("amazon.com"))
        assertEquals("Notspotify.com", siteDisplayName("notspotify.com"))
    }

    @Test
    fun byName() {
        assertEquals(false, DrmHosts.named("Prime Video")?.music)
        assertEquals(true, DrmHosts.named("Spotify")?.music)
        assertNull(DrmHosts.named("YouTube"))
        assertNull(DrmHosts.named(null))
    }
}
