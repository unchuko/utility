package app.unchuko.lock

import app.unchuko.nav.ImportCookies
import app.unchuko.nav.Login
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RouteGateTest {
    @Test
    fun externalRouteDeferredUntilUnlocked() {
        val login = Login("instagram.com")
        assertNull(routeWhenUnlocked(login, LockStatus.Loading))
        assertNull(routeWhenUnlocked(login, LockStatus.Locked))
        assertNull(routeWhenUnlocked(ImportCookies, LockStatus.Locked))
        assertEquals(login, routeWhenUnlocked(login, LockStatus.Unlocked))
        assertEquals(ImportCookies, routeWhenUnlocked(ImportCookies, LockStatus.Unlocked))
        assertNull(routeWhenUnlocked(null, LockStatus.Unlocked))
    }
}
