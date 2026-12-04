package app.unchuko.login

import app.unchuko.nav.LOGIN_DOMAINS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LoginSitesTest {
    @Test
    fun loginRejectsDomainOutsideAllowList() {
        assertNull(loginSiteFor("evil.example"))
        assertNull(loginSiteFor("instagram.com.evil.example"))
        assertNull(loginSiteFor("google.com"))
        assertNull(loginSiteFor("cdninstagram.com"))
        assertNull(loginSiteFor(""))
        assertNull(loginSiteFor("https://instagram.com"))
        LOGIN_DOMAINS.forEach { d ->
            val site = loginSiteFor(d)
            assertNotNull(d, site)
            assertEquals(d, site!!.domain)
            assertTrue(site.startUrl, site.startUrl.startsWith("https://"))
            // The start page itself must be inside the site's own allow-list.
            assertTrue(site.startUrl, isAllowedHost(d, java.net.URI(site.startUrl).host))
        }
    }

    @Test
    fun mainFrameOffListBlocked() {
        // Main-frame loads (incl. POST form submissions, which skip shouldOverrideUrlLoading) off the list: blocked.
        assertTrue(blocksMainFrame("instagram.com", "https", "evil.example", isForMainFrame = true))
        assertTrue(blocksMainFrame("instagram.com", "https", "instagram.com.evil.example", isForMainFrame = true))
        assertTrue(blocksMainFrame("instagram.com", "https", "accounts.google.com", isForMainFrame = true))
        assertTrue(blocksMainFrame("instagram.com", "http", "www.instagram.com", isForMainFrame = true))
        assertTrue(blocksMainFrame("instagram.com", "data", null, isForMainFrame = true))
        assertTrue(blocksMainFrame("instagram.com", null, null, isForMainFrame = true))
        assertTrue(blocksMainFrame("evil.example", "https", "evil.example", isForMainFrame = true))
        // Allowed main frames load.
        assertFalse(blocksMainFrame("instagram.com", "https", "www.instagram.com", isForMainFrame = true))
        assertFalse(blocksMainFrame("instagram.com", "HTTPS", "WWW.INSTAGRAM.COM", isForMainFrame = true))
        assertFalse(blocksMainFrame("youtube.com", "https", "accounts.google.com", isForMainFrame = true))
        // Sub-resources / sub-frames are left alone (CDNs, captchas).
        assertFalse(blocksMainFrame("instagram.com", "https", "www.google.com", isForMainFrame = false))
        assertFalse(blocksMainFrame("instagram.com", "https", "evil.example", isForMainFrame = false))
    }

    @Test
    fun navigationOutsideSiteHostsGoesToBrowser() {
        assertTrue(isAllowedHost("instagram.com", "www.instagram.com"))
        assertTrue(isAllowedHost("instagram.com", "instagram.com"))
        assertTrue(isAllowedHost("instagram.com", "scontent.cdninstagram.com"))
        assertTrue(isAllowedHost("instagram.com", "WWW.INSTAGRAM.COM."))
        assertTrue(isAllowedHost("youtube.com", "accounts.google.com"))
        assertTrue(isAllowedHost("music.youtube.com", "accounts.google.com"))
        assertTrue(isAllowedHost("x.com", "api.twitter.com"))
        assertTrue(isAllowedHost("facebook.com", "static.xx.fbcdn.net"))

        assertFalse(isAllowedHost("instagram.com", "evilinstagram.com"))
        assertFalse(isAllowedHost("instagram.com", "instagram.com.evil.example"))
        assertFalse(isAllowedHost("instagram.com", "accounts.google.com"))
        assertFalse(isAllowedHost("tiktok.com", "www.youtube.com"))
        assertFalse(isAllowedHost("x.com", "t.co"))
        assertFalse(isAllowedHost("instagram.com", null))
        assertFalse(isAllowedHost("instagram.com", ""))
        assertFalse(isAllowedHost("evil.example", "evil.example"))
    }
}
