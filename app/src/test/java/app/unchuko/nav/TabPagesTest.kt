package app.unchuko.nav

import app.unchuko.design.components.Tab
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TabPagesTest {
    @Test
    fun pagesFollowTabBarOrder() {
        assertEquals(listOf(Tab.Home, Tab.Library, Tab.Downloads, Tab.Settings), TAB_PAGES)
        assertEquals(4, TAB_PAGE_COUNT)
    }

    @Test
    fun pageAndTabRoundTrip() {
        Tab.entries.forEach { assertEquals(it, tabAt(pageOf(it))) }
        assertEquals(0, pageOf(Tab.Home))
        assertEquals(1, pageOf(Tab.Library))
        assertEquals(2, pageOf(Tab.Downloads))
        assertEquals(3, pageOf(Tab.Settings))
    }

    @Test
    fun outOfRangePageClamps() {
        assertEquals(Tab.Home, tabAt(-1))
        assertEquals(Tab.Settings, tabAt(9))
    }

    @Test
    fun backFromNonHomeTabGoesHomeAndFromHomeFallsThrough() {
        assertNull(backTargetPage(pageOf(Tab.Home)))
        assertEquals(0, backTargetPage(pageOf(Tab.Library)))
        assertEquals(0, backTargetPage(pageOf(Tab.Downloads)))
        assertEquals(0, backTargetPage(pageOf(Tab.Settings)))
    }

    @Test
    fun tabRoutesMapToTabsAndOthersDoNot() {
        assertEquals(Tab.Home, tabForRoute(Home))
        assertEquals(Tab.Library, tabForRoute(Library))
        assertEquals(Tab.Downloads, tabForRoute(Downloads))
        assertEquals(Tab.Settings, tabForRoute(Settings))
        assertNull(tabForRoute(Tabs))
        assertNull(tabForRoute(Player(1)))
        assertNull(tabForRoute(Login("x.com")))
        assertNull(tabForRoute(ImportCookies))
        assertNull(tabForRoute(HiddenItems))
        assertNull(tabForRoute(null))
    }
}
