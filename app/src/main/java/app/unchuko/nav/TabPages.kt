package app.unchuko.nav

import app.unchuko.design.components.Tab

// Pure tab <-> pager-page decisions for the [Tabs] host (swipe between tabs).

/** Pages of the tab pager, in tab-bar order. */
val TAB_PAGES: List<Tab> = Tab.entries

val TAB_PAGE_COUNT: Int get() = TAB_PAGES.size

/** Pager page that shows [tab]. */
fun pageOf(tab: Tab): Int = TAB_PAGES.indexOf(tab)

/** Tab shown on pager [page]; out-of-range pages clamp to the nearest tab. */
fun tabAt(page: Int): Tab = TAB_PAGES[page.coerceIn(0, TAB_PAGES.lastIndex)]

/**
 * Page Back should go to from [page], or null to let Back fall through (leave the app). Mirrors the old
 * per-tab back stack: any non-Home tab sat directly above Home, so Back returned to Home.
 */
fun backTargetPage(page: Int): Int? = pageOf(Tab.Home).takeIf { tabAt(page) != Tab.Home }

/** The tab a legacy tab route object ([Home], [Library], [Downloads], [Settings]) stands for, else null. */
fun tabForRoute(route: Any?): Tab? = when (route) {
    Home -> Tab.Home
    Library -> Tab.Library
    Downloads -> Tab.Downloads
    Settings -> Tab.Settings
    else -> null
}
