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
}
