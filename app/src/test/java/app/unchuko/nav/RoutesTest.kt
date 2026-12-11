package app.unchuko.nav

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RoutesTest {
    @Test
    fun parseExternalRouteRejectsUnknownDomain() {
        assertNull(parseExternalRoute("login:evil.example"))
        assertNull(parseExternalRoute("login:instagram.com.evil.example"))
        assertNull(parseExternalRoute("login:https://instagram.com"))
        assertNull(parseExternalRoute("login:"))
        assertNull(parseExternalRoute("settings"))
        assertNull(parseExternalRoute(null))
        assertEquals(Login("instagram.com"), parseExternalRoute("login:instagram.com"))
        assertEquals(Login("music.youtube.com"), parseExternalRoute("login:music.youtube.com"))
        assertEquals(ImportCookies, parseExternalRoute("import-cookies"))
    }

    @Test
    fun parseExternalRouteTrims() {
        assertEquals(Login("x.com"), parseExternalRoute("login:  x.com \n"))
        assertEquals(Login("vimeo.com"), parseExternalRoute("  login:vimeo.com"))
        assertEquals(ImportCookies, parseExternalRoute(" import-cookies "))
    }

    @Test
    fun parseExternalRouteCarriesOnlyASingleHttpResumeUrl() {
        val url = "https://www.facebook.com/x/videos/1"
        assertEquals(Login("facebook.com", resumeUrl = url), parseExternalRoute("login:facebook.com", url))
        assertEquals(Login("facebook.com", resumeUrl = url), parseExternalRoute("login:facebook.com", "  $url\n"))
        assertEquals(Login("facebook.com"), parseExternalRoute("login:facebook.com", null))
        assertEquals(Login("facebook.com"), parseExternalRoute("login:facebook.com", "javascript:alert(1)"))
        assertEquals(Login("facebook.com"), parseExternalRoute("login:facebook.com", "file:///sdcard/x"))
        assertEquals(Login("facebook.com"), parseExternalRoute("login:facebook.com", "watch $url"))
        assertEquals(Login("facebook.com"), parseExternalRoute("login:facebook.com", "$url $url"))
        assertEquals(Login("facebook.com"), parseExternalRoute("login:facebook.com", "https://x.com/" + "a".repeat(MAX_RESUME_URL)))
        // Only login routes take one; an unknown domain is still rejected.
        assertEquals(ImportCookies, parseExternalRoute("import-cookies", url))
        assertNull(parseExternalRoute("login:evil.example", url))
    }
}
