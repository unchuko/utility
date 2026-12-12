package app.unchuko

import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import app.unchuko.design.UnchukoTheme
import app.unchuko.design.components.spotlightTarget
import app.unchuko.onboarding.TIP_DOWNLOADS
import app.unchuko.onboarding.TIP_LIBRARY
import app.unchuko.onboarding.TIP_SETTINGS
import app.unchuko.design.components.LocalScrollToTopRequests
import app.unchuko.design.components.Tab
import app.unchuko.design.components.UTabBar
import app.unchuko.downloads.DownloadsScreen
import app.unchuko.home.AndroidClipboardSource
import app.unchuko.home.HomeScreen
import app.unchuko.login.ImportCookiesScreen
import app.unchuko.login.LoginScreen
import app.unchuko.login.SignInFollowUp
import app.unchuko.library.LibraryScreen
import app.unchuko.library.PrewarmLibrary
import app.unchuko.music.NowPlayingScreen
import app.unchuko.music.showVideoRoute
import app.unchuko.player.PlayerController
import app.unchuko.player.PauseMinimizedVideoOnStop
import app.unchuko.player.PlayerRoute
import app.unchuko.player.canMinimize
import app.unchuko.player.showsMiniVideo
import app.unchuko.nav.About
import app.unchuko.nav.Appearance
import app.unchuko.nav.ImportCookies
import app.unchuko.nav.Login
import app.unchuko.nav.NowPlaying
import app.unchuko.nav.Player
import app.unchuko.nav.PrivacySecurity
import app.unchuko.nav.TAB_PAGE_COUNT
import app.unchuko.nav.Tabs
import app.unchuko.nav.backTargetPage
import app.unchuko.nav.SWIPED_AWAY_POP_MS
import app.unchuko.nav.navEnter
import app.unchuko.nav.navExit
import app.unchuko.nav.navPopEnter
import app.unchuko.nav.navPopExit
import app.unchuko.nav.showTabPage
import app.unchuko.nav.pageOf
import app.unchuko.nav.tabAt
import app.unchuko.nav.tabForRoute
import app.unchuko.nav.SignedInSites
import app.unchuko.about.AboutScreen
import app.unchuko.appearance.AppearanceScreen
import app.unchuko.nav.DownloadOptions
import app.unchuko.nav.EntryExit
import app.unchuko.nav.HiddenItems
import app.unchuko.nav.SmartPresets
import app.unchuko.nav.YtDlp
import app.unchuko.settings.DownloadSettingsScreen
import app.unchuko.settings.HiddenItemsScreen
import app.unchuko.settings.PrivacySecurityScreen
import app.unchuko.settings.SettingsNav
import app.unchuko.settings.SettingsScreen
import app.unchuko.settings.SmartPresetsScreen
import app.unchuko.settings.YtDlpScreen
import app.unchuko.settings.SignedInSitesScreen
import app.unchuko.design.motion.UMotion
import app.unchuko.ui.LocalBottomInset
import app.unchuko.ui.TabChrome
import app.unchuko.ui.frozenWhile
import app.unchuko.ui.tabChrome
import app.unchuko.ui.LocalSnackbar
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject

/**
 * Root of the main app: NavHost, the glass tab bar overlay and the mini-player slot above it (Ruling R19).
 * @param pendingRoute an external route (from [app.unchuko.nav.parseExternalRoute]) to open once.
 * @param miniPlayer the mini-player slot; its `open` callback goes to the video screen for a minimized video,
 *   else to Now Playing.
 */
@Composable
fun AppShell(
    pendingRoute: Any? = null,
    onRouteConsumed: () -> Unit = {},
    miniPlayer: (@Composable (open: () -> Unit) -> Unit)? = null,
    onHomeShown: (Boolean) -> Unit = {},
) {
    val nav = rememberNavController()
    val snackbar = remember { SnackbarHostState() }
    val shellScope = rememberCoroutineScope()
    val context = LocalContext.current
    val lock: app.unchuko.lock.LockController = org.koin.compose.koinInject()
    val density = LocalDensity.current
    var overlayHeight by remember { mutableStateOf(0.dp) }

    // The four tabs are pages of one pager inside the single Tabs destination; hoisted so the tab bar
    // (outside the NavHost) binds to it, and saveable so the selected tab survives recreation.
    val pager = rememberPagerState { TAB_PAGE_COUNT }
    val reduced = UnchukoTheme.reducedMotion
    // Re-tapping the selected tab scrolls that tab's list to the top (its CollapsingLargeTitleScaffold listens).
    val reselected = remember { MutableSharedFlow<Tab>(extraBufferCapacity = 1) }
    fun selectTab(tab: Tab) {
        val page = pageOf(tab)
        if (pager.currentPage == page && pager.targetPage == page) {
            reselected.tryEmit(tab)
        } else {
            // More than one page away: jump to the neighbour, animate only the last page (F6).
            shellScope.launch { pager.showTabPage(page, reduced) }
        }
    }

    // A swipe down threw the video screen off the bottom (minimized): that pop back to the tabs crossfades
    // quickly, as nothing of the player is left to fade. ⌄ / Back drop it as a modal (NavMotion.kt). Set on each Player pop.
    var swipedAway by remember { mutableStateOf(false) }
    val entry by nav.currentBackStackEntryAsState()
    val dest = entry?.destination
    // Tab bar + mini player come and go with the Tabs destination's own transition (F1).
    val chrome = remember { TabChrome() }
    // A minimized video pauses on leaving the app even where the mini player isn't shown (Ruling R9).
    PauseMinimizedVideoOnStop(playerOnTop = dest?.hasRoute<Player>() == true)
    // Onboarding tips run only while the Home tab is showing (collected here, so AppShell doesn't recompose per page).
    val homeShown by rememberUpdatedState(onHomeShown)
    val onTabs = dest.isTabs()
    LaunchedEffect(onTabs, pager) {
        snapshotFlow { onTabs && pager.settledPage == pageOf(Tab.Home) }.collect { homeShown(it) }
    }

    LaunchedEffect(pendingRoute) {
        if (pendingRoute != null) {
            val targetTab = tabForRoute(pendingRoute)
            // Guard for future tab deep links: EXTRA_ROUTE yields only Login/ImportCookies today.
            if (targetTab != null) {
                nav.popBackStack<Tabs>(inclusive = false)
                pager.scrollToPage(pageOf(targetTab))
            } else {
                nav.navigate(pendingRoute) { launchSingleTop = true }
            }
            onRouteConsumed()
        }
    }

    val appMessages: app.unchuko.update.AppMessages = org.koin.compose.koinInject()
    LaunchedEffect(appMessages) { appMessages.messages.collect { snackbar.showSnackbar(it) } }

    CompositionLocalProvider(
        LocalSnackbar provides snackbar,
    ) {
        Box(Modifier.fillMaxSize().background(UnchukoTheme.colors.bg)) {
            NavHost(
                navController = nav,
                startDestination = Tabs,
                modifier = Modifier.fillMaxSize(),
                enterTransition = { navEnter(reduced) },
                exitTransition = { navExit(reduced) },
                popEnterTransition = { navPopEnter(reduced, swipedAway) },
                popExitTransition = { navPopExit(reduced, swipedAway) },
            ) {
                composable<Tabs> {
                    val leaving = chrome.tieTo(
                        this,
                        reduced,
                        enterMillis = if (swipedAway) SWIPED_AWAY_POP_MS else UMotion.MediumMillis,
                        // The swipe-away timing is for that one pop only; later pops back to the tabs take 250 ms.
                        onShown = { swipedAway = false },
                    )
                    // Only the tab pages clear the chrome; a leaving Tabs screen keeps its inset so it doesn't jump.
                    val bottomInset = frozenWhile(leaving, overlayHeight)
                    // Library's data stays loaded behind the other tabs (F14; beyondViewportPageCount stays 0).
                    PrewarmLibrary()
                    val pagerScope = rememberCoroutineScope()
                    // Back from a non-Home tab returns to Home, as with the old per-tab back stack.
                    BackHandler(enabled = backTargetPage(pager.currentPage) != null) {
                        backTargetPage(pager.currentPage)?.let { pagerScope.launch { pager.showTabPage(it, reduced) } }
                    }
                    HorizontalPager(state = pager, modifier = Modifier.fillMaxSize()) { page ->
                        val pageTab = tabAt(page)
                        val scrollToTop = remember(pageTab) { reselected.filter { it == pageTab }.map { } }
                        CompositionLocalProvider(LocalScrollToTopRequests provides scrollToTop, LocalBottomInset provides bottomInset) {
                            when (pageTab) {
                                Tab.Home -> HomeScreen(
                                    vm = koinViewModel(),
                                    onOpenUrl = {
                                        // Ruling R18: our own ShareActivity must not trip "Immediately" auto-lock.
                                        lock.expectExternalActivity()
                                        openFormatSheet(context, it)
                                    },
                                    onPlay = { nav.navigate(Player(it)) },
                                    onSeeAll = { selectTab(Tab.Library) },
                                    readClipboard = { AndroidClipboardSource(context).primaryText() },
                                )
                                Tab.Library -> LibraryScreen(
                                    vm = koinViewModel(),
                                    onPlay = { id, audio -> nav.navigate(Player(id, audio)) },
                                    onOpenNowPlaying = { nav.navigate(NowPlaying) { launchSingleTop = true } },
                                    // Settling on another tab ends a selection (an abandoned swipe doesn't).
                                    isCurrentTab = pager.settledPage == page,
                                )
                                Tab.Downloads -> {
                                    DownloadsScreen(
                                        vm = koinViewModel(),
                                        onOpenLogin = { site, taskId -> nav.navigate(Login(site, retryTaskId = taskId)) },
                                        onPlay = { nav.navigate(Player(it)) },
                                        // Settling on another tab ends a selection (an abandoned swipe doesn't).
                                        isCurrentTab = pager.settledPage == page,
                                    )
                                }
                                Tab.Settings -> {
                                    fun go(route: Any) = nav.navigate(route) { launchSingleTop = true }
                                    SettingsScreen(
                                        SettingsNav(
                                            appearance = { go(Appearance) },
                                            downloads = { go(DownloadOptions) },
                                            smartPresets = { go(SmartPresets) },
                                            privacy = { go(PrivacySecurity) },
                                            signedInSites = { go(SignedInSites) },
                                            hiddenItems = { go(HiddenItems) },
                                            ytDlp = { go(YtDlp) },
                                            about = { go(About) },
                                        )
                                    )
                                }
                            }
                        }
                    }
                }
                composable<PrivacySecurity> {
                    PrivacySecurityScreen(
                        onBack = { nav.popBackStack() },
                        onSignedInSites = { nav.navigate(SignedInSites) { launchSingleTop = true } },
                        onImportCookies = { nav.navigate(ImportCookies) { launchSingleTop = true } },
                    )
                }
                composable<Player> { backStackEntry ->
                    val route = backStackEntry.toRoute<Player>()
                    // Pops this entry only (the swipe's pop comes after its throw; a deep link may be on top by then).
                    val exit = remember(backStackEntry) {
                        EntryExit(backStackEntry.id, { nav.currentBackStackEntry?.id }) { swiped ->
                            swipedAway = swiped
                            nav.popBackStack()
                        }
                    }
                    val onTop = entry?.id == backStackEntry.id
                    LaunchedEffect(exit, onTop) { if (onTop) exit.onTop() }
                    // Minimize only when popping lands on a tab screen, where the mini player shows (Ruling R9).
                    val minimizable = remember(backStackEntry) {
                        canMinimize(previousRouteIsTab = nav.previousBackStackEntry?.destination.isTabs())
                    }
                    PlayerRoute(
                        itemId = route.itemId,
                        audioOnly = route.audioOnly,
                        fromHidden = route.fromHidden,
                        canMinimize = minimizable,
                        onClose = { exit.leave(swipedAway = false) },
                        onSwipedAway = { exit.leave(swipedAway = true) },
                        onOpenNowPlaying = {
                            nav.navigate(NowPlaying) {
                                popUpTo<Player> { inclusive = true }
                                launchSingleTop = true
                            }
                        },
                    )
                }
                composable<NowPlaying> {
                    val controller: PlayerController = koinInject()
                    NowPlayingScreen(
                        onClose = { nav.popBackStack() },
                        onShowVideo = { itemId ->
                            // Only the item that is playing: its isHidden decides the Hidden-items pass.
                            val item = controller.nowPlaying.value?.item?.takeIf { it.id == itemId }
                            if (item != null) {
                                nav.navigate(showVideoRoute(item)) {
                                    popUpTo<NowPlaying> { inclusive = true }
                                }
                            }
                        },
                    )
                }
                composable<Appearance> { AppearanceScreen(onBack = { nav.popBackStack() }) }
                composable<SignedInSites> { SignedInSitesScreen(onBack = { nav.popBackStack() }) }
                composable<About> {
                    // "Show tips again": back to the Home tab, where the tips start.
                    AboutScreen(onBack = { nav.popBackStack() }, onShowTips = {
                        nav.popBackStack<Tabs>(inclusive = false)
                        shellScope.launch { pager.scrollToPage(pageOf(Tab.Home)) }
                    })
                }
                composable<DownloadOptions> { DownloadSettingsScreen(onBack = { nav.popBackStack() }) }
                composable<SmartPresets> { SmartPresetsScreen(onBack = { nav.popBackStack() }) }
                composable<YtDlp> { YtDlpScreen(onBack = { nav.popBackStack() }) }
                composable<HiddenItems> {
                    HiddenItemsScreen(
                        onBack = { nav.popBackStack() },
                        onPlay = { nav.navigate(it) },
                        onPrivacySecurity = {
                            nav.navigate(PrivacySecurity) {
                                popUpTo<HiddenItems> { inclusive = true }
                                launchSingleTop = true
                            }
                        },
                    )
                }
                composable<Login> { backStackEntry ->
                    val route = backStackEntry.toRoute<Login>()
                    val queue: app.unchuko.download.DownloadQueue = koinInject()
                    val followUp = remember(backStackEntry) {
                        SignInFollowUp(
                            route,
                            openSheet = { url ->
                                // Ruling R18: our own ShareActivity must not trip "Immediately" auto-lock.
                                lock.expectExternalActivity()
                                openFormatSheet(context, url, afterSignIn = true)
                            },
                            retryDownload = { id -> shellScope.launch { queue.retry(id) } },
                        )
                    }
                    // Pops this entry only (a late callback must not pop whatever is on top by then).
                    fun popThis() {
                        if (nav.currentBackStackEntry?.id == backStackEntry.id) nav.popBackStack()
                    }
                    LoginScreen(
                        domain = route.domain,
                        onClose = ::popThis,
                        onSignedIn = {
                            popThis()
                            followUp.onSignedIn()
                        },
                    )
                }
                composable<ImportCookies> {
                    ImportCookiesScreen(onDone = { message ->
                        nav.popBackStack()
                        if (message != null) shellScope.launch { snackbar.showSnackbar(message) }
                    })
                }
            }

            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
                SnackbarHost(snackbar, Modifier.padding(horizontal = 16.dp))
                if (chrome.composed) {
                    Column(
                        Modifier
                            .onSizeChanged { overlayHeight = with(density) { it.height.toDp() } }
                            .tabChrome(chrome),
                    ) {
                        miniPlayer?.let { slot ->
                            val controller: PlayerController = koinInject()
                            slot {
                                // A minimized video reopens its screen (reattach, no restart); audio → Now Playing.
                                val item = controller.nowPlaying.value?.item
                                if (item != null && showsMiniVideo(item.kind, controller.video.value.audioOnly)) {
                                    nav.navigate(showVideoRoute(item)) { launchSingleTop = true }
                                } else {
                                    nav.navigate(NowPlaying) { launchSingleTop = true }
                                }
                            }
                        }
                        PagerTabBar(pager, onSelect = { selectTab(it) })
                    }
                }
            }
        }
    }
}

/**
 * Tab bar bound to [pager]. Highlights the target page, so a tap across tabs (or a settling swipe) selects the
 * destination at once without flashing intermediate tabs for TalkBack. Reads pager state in its own scope so
 * page changes recompose only the bar, not AppShell.
 */
@Composable
private fun PagerTabBar(pager: PagerState, onSelect: (Tab) -> Unit) {
    val selected by remember(pager) { derivedStateOf { tabAt(pager.targetPage) } }
    UTabBar(selected = selected, onSelect = onSelect, itemModifier = { Modifier.spotlightTarget(tipTargetOf(it)) })
}

/** Spotlight target id of a tab item (Home has none; its tip points at the paste field). */
private fun tipTargetOf(tab: Tab): String = when (tab) {
    Tab.Home -> "tab.home"
    Tab.Library -> TIP_LIBRARY
    Tab.Downloads -> TIP_DOWNLOADS
    Tab.Settings -> TIP_SETTINGS
}

/** True for the tab host (tab bar + mini player shown); false for non-tab screens. */
private fun NavDestination?.isTabs(): Boolean = this?.hasRoute<Tabs>() == true

/**
 * Format sheet for a URL (Ruling R18): ShareActivity with ACTION_SEND text/plain. [afterSignIn]: it follows a
 * sign-in for this link (ShareActivity.EXTRA_AFTER_SIGN_IN).
 */
fun openFormatSheet(context: Context, url: String, afterSignIn: Boolean = false) {
    context.startActivity(formatSheetIntent(context, url, afterSignIn))
}

internal fun formatSheetIntent(context: Context, url: String, afterSignIn: Boolean = false): Intent =
    Intent(context, ShareActivity::class.java)
        .setAction(Intent.ACTION_SEND)
        .setType("text/plain")
        .putExtra(Intent.EXTRA_TEXT, url)
        .apply { if (afterSignIn) putExtra(ShareActivity.EXTRA_AFTER_SIGN_IN, true) }
