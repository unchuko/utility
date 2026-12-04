package app.unchuko

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import app.unchuko.design.UnchukoTheme
import app.unchuko.design.components.Tab
import app.unchuko.design.components.UTabBar
import app.unchuko.downloads.DownloadsScreen
import app.unchuko.home.AndroidClipboardSource
import app.unchuko.home.HomeScreen
import app.unchuko.login.ImportCookiesScreen
import app.unchuko.login.LoginScreen
import app.unchuko.library.LibraryScreen
import app.unchuko.music.NowPlayingScreen
import app.unchuko.music.showVideoRoute
import app.unchuko.player.PlayerController
import app.unchuko.player.PauseMinimizedVideoOnStop
import app.unchuko.player.PlayerRoute
import app.unchuko.player.canMinimize
import app.unchuko.player.showsMiniVideo
import app.unchuko.nav.About
import app.unchuko.nav.Appearance
import app.unchuko.nav.Downloads
import app.unchuko.nav.Home
import app.unchuko.nav.ImportCookies
import app.unchuko.nav.Library
import app.unchuko.nav.Login
import app.unchuko.nav.NowPlaying
import app.unchuko.nav.Player
import app.unchuko.nav.PrivacySecurity
import app.unchuko.nav.Settings
import app.unchuko.nav.SignedInSites
import app.unchuko.about.AboutScreen
import app.unchuko.appearance.AppearanceScreen
import app.unchuko.nav.DownloadOptions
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
import app.unchuko.ui.LocalBottomInset
import app.unchuko.ui.LocalSnackbar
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
) {
    val nav = rememberNavController()
    val snackbar = remember { SnackbarHostState() }
    val shellScope = rememberCoroutineScope()
    val context = LocalContext.current
    val lock: app.unchuko.lock.LockController = org.koin.compose.koinInject()
    val density = LocalDensity.current
    var overlayHeight by remember { mutableStateOf(0.dp) }

    val entry by nav.currentBackStackEntryAsState()
    val dest = entry?.destination
    val tab = dest.tab()
    // A minimized video pauses on leaving the app even where the mini player isn't shown (Ruling R9).
    PauseMinimizedVideoOnStop(playerOnTop = dest?.hasRoute<Player>() == true)

    LaunchedEffect(pendingRoute) {
        if (pendingRoute != null) {
            nav.navigate(pendingRoute) { launchSingleTop = true }
            onRouteConsumed()
        }
    }

    CompositionLocalProvider(
        LocalBottomInset provides if (tab != null) overlayHeight else 0.dp,
        LocalSnackbar provides snackbar,
    ) {
        Box(Modifier.fillMaxSize().background(UnchukoTheme.colors.bg)) {
            NavHost(navController = nav, startDestination = Home, modifier = Modifier.fillMaxSize()) {
                composable<Home> {
                    HomeScreen(
                        vm = koinViewModel(),
                        onOpenUrl = {
                            // Ruling R18: our own ShareActivity must not trip "Immediately" auto-lock.
                            lock.expectExternalActivity()
                            openFormatSheet(context, it)
                        },
                        onPlay = { nav.navigate(Player(it)) },
                        onSeeAll = { nav.selectTab(Tab.Library) },
                        readClipboard = { AndroidClipboardSource(context).primaryText() },
                    )
                }
                composable<Library> {
                    LibraryScreen(vm = koinViewModel(), onPlay = { id, audio -> nav.navigate(Player(id, audio)) })
                }
                composable<Downloads> {
                    DownloadsScreen(
                        vm = koinViewModel(),
                        onOpenLogin = { nav.navigate(Login(it)) },
                        onPlay = { nav.navigate(Player(it)) },
                    )
                }
                composable<Settings> {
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
                composable<PrivacySecurity> {
                    PrivacySecurityScreen(
                        onBack = { nav.popBackStack() },
                        onSignedInSites = { nav.navigate(SignedInSites) { launchSingleTop = true } },
                        onImportCookies = { nav.navigate(ImportCookies) { launchSingleTop = true } },
                    )
                }
                composable<Player> { backStackEntry ->
                    val route = backStackEntry.toRoute<Player>()
                    // Minimize only when popping lands on a tab screen, where the mini player shows (Ruling R9).
                    val minimizable = remember(backStackEntry) {
                        canMinimize(previousRouteIsTab = nav.previousBackStackEntry?.destination.tab() != null)
                    }
                    PlayerRoute(
                        itemId = route.itemId,
                        audioOnly = route.audioOnly,
                        fromHidden = route.fromHidden,
                        canMinimize = minimizable,
                        onClose = { nav.popBackStack() },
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
                composable<About> { AboutScreen(onBack = { nav.popBackStack() }) }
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
                composable<Login> { LoginScreen(domain = it.toRoute<Login>().domain, onClose = { nav.popBackStack() }) }
                composable<ImportCookies> {
                    ImportCookiesScreen(onDone = { message ->
                        nav.popBackStack()
                        if (message != null) shellScope.launch { snackbar.showSnackbar(message) }
                    })
                }
            }

            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
                SnackbarHost(snackbar, Modifier.padding(horizontal = 16.dp))
                if (tab != null) {
                    Column(Modifier.onSizeChanged { overlayHeight = with(density) { it.height.toDp() } }) {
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
                        UTabBar(selected = tab, onSelect = { nav.selectTab(it) })
                    }
                }
            }
        }
    }
}

/** The tab a destination belongs to, or null for non-tab screens (no tab bar, no mini player). */
private fun NavDestination?.tab(): Tab? = when {
    this == null -> null
    hasRoute<Home>() -> Tab.Home
    hasRoute<Library>() -> Tab.Library
    hasRoute<Downloads>() -> Tab.Downloads
    hasRoute<Settings>() -> Tab.Settings
    else -> null
}

private fun NavHostController.selectTab(tab: Tab) {
    val route: Any = when (tab) {
        Tab.Home -> Home
        Tab.Library -> Library
        Tab.Downloads -> Downloads
        Tab.Settings -> Settings
    }
    navigate(route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

/** Format sheet for a URL (Ruling R18): ShareActivity with ACTION_SEND text/plain. */
fun openFormatSheet(context: Context, url: String) {
    context.startActivity(
        Intent(context, ShareActivity::class.java)
            .setAction(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT, url)
    )
}
