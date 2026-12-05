package app.unchuko

import android.app.PictureInPictureParams
import android.content.Intent
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import app.unchuko.onboarding.WelcomeScreen
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import app.unchuko.appearance.AppIcon
import app.unchuko.appearance.splashTheme
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.unchuko.data.settings.SettingsStore
import app.unchuko.data.settings.ThemeSettings
import app.unchuko.design.UnchukoTheme
import app.unchuko.lock.LockController
import app.unchuko.lock.LockGate
import app.unchuko.lock.PipLockEvent
import app.unchuko.lock.pipLockEvent
import app.unchuko.lock.routeWhenUnlocked
import app.unchuko.lock.secureWindowWhileLockEnabled
import app.unchuko.nav.parseExternalRoute
import app.unchuko.player.AutoPip
import app.unchuko.player.PlayerMiniBar
import kotlinx.coroutines.launch
import app.unchuko.ui.LocalResumeGeneration
import org.koin.android.ext.android.inject

/** FragmentActivity (a ComponentActivity) so BiometricPrompt can attach to it. */
class MainActivity : FragmentActivity() {
    companion object {
        /** Deep-link route extra, e.g. "login:instagram.com" or "import-cookies". */
        const val EXTRA_ROUTE = "route"
        const val ROUTE_LOGIN_PREFIX = "login:"
        const val ROUTE_IMPORT_COOKIES = "import-cookies"
    }

    private val settings: SettingsStore by inject()
    private val lock: LockController by inject()
    private val autoPip: AutoPip by inject()
    private var pendingRoute by mutableStateOf<Any?>(null)
    private var resumeGeneration by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        secureWindowWhileLockEnabled(settings.lock)
        syncAutoPip()
        // Loaded once per activity; null until DataStore has answered (no default-theme flash).
        val themeState = settings.theme.stateIn(lifecycleScope, SharingStarted.Eagerly, null)
        val onboardedState = settings.downloads.map { it.onboarded }.stateIn(lifecycleScope, SharingStarted.Eagerly, null)
        splash.setKeepOnScreenCondition { !shellReady(themeState.value, onboardedState.value) }
        syncSplashIcon()
        // On recreation the route was already opened; the restored back stack has it.
        if (savedInstanceState == null) pendingRoute = parseExternalRoute(intent?.getStringExtra(EXTRA_ROUTE))
        setContent {
            val loadedTheme by themeState.collectAsStateWithLifecycle()
            val onboarded by onboardedState.collectAsStateWithLifecycle()
            val theme = loadedTheme
            // Render nothing until both are loaded (the splash covers this).
            if (theme == null || !shellReady(theme, onboarded)) return@setContent
            UnchukoTheme(mode = theme.mode, accent = theme.accent, highContrast = theme.highContrast) {
                val lockStatus by lock.status.collectAsStateWithLifecycle()
                LockGate(lock) {
                    if (onboarded != true) {
                        // Ruling R29: Welcome until "Get Started"; a pending deep link waits until after it.
                        WelcomeScreen()
                    } else {
                        CompositionLocalProvider(LocalResumeGeneration provides resumeGeneration) {
                            // A deep link (login / cookie import) waits behind the lock until it is unlocked.
                            UnchukoRoot(
                                pendingRoute = routeWhenUnlocked(pendingRoute, lockStatus),
                                onRouteConsumed = { pendingRoute = null },
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        lock.onForeground()
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) lock.onBackground()
    }

    /** PiP pauses without stopping: lock as if backgrounded, re-check on expanding back (LockGate covers it). */
    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        val started = lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        when (pipLockEvent(isInPictureInPictureMode, started)) {
            PipLockEvent.Background -> lock.onBackground()
            PipLockEvent.Foreground -> lock.onForeground()
            null -> Unit
        }
    }

    override fun onResume() {
        super.onResume()
        resumeGeneration++
    }

    /** API 26–30 fallback for auto-PiP (31+ uses setAutoEnterEnabled, see [syncAutoPip]). */
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S && autoPip.eligible.value && !isInPictureInPictureMode) {
            try {
                enterPictureInPictureMode(PictureInPictureParams.Builder().setAspectRatio(autoPip.aspect).build())
            } catch (_: IllegalStateException) {
                // PiP unsupported or disabled by the user.
            } catch (_: IllegalArgumentException) {
                // Aspect out of range (pipAspect clamps, so not expected).
            }
        }
    }

    /** API 31+: keep the window's auto-enter flag + aspect in sync with the video screen. */
    /** API 33+: the next launch's system splash shows the chosen app icon (kept in sync as it changes). */
    private fun syncSplashIcon() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        lifecycleScope.launch {
            settings.theme.map { AppIcon.fromKey(it.appIcon) }.distinctUntilChanged().collect { icon ->
                splashScreen.setSplashScreenTheme(icon.splashTheme)
            }
        }
    }

    private fun syncAutoPip() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        lifecycleScope.launch {
            autoPip.params.collect { (eligible, aspect) ->
                try {
                    setPictureInPictureParams(
                        PictureInPictureParams.Builder().setAutoEnterEnabled(eligible).setAspectRatio(aspect).build(),
                    )
                } catch (_: IllegalStateException) {
                    // PiP unsupported on this device.
                } catch (_: IllegalArgumentException) {
                    // Aspect out of range (pipAspect clamps, so not expected).
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        parseExternalRoute(intent.getStringExtra(EXTRA_ROUTE))?.let { pendingRoute = it }
    }
}

/** The UI (and splash dismissal) waits for both the saved theme and the onboarding flag. */
fun shellReady(theme: ThemeSettings?, onboarded: Boolean?): Boolean = theme != null && onboarded != null

@Composable
fun UnchukoRoot(pendingRoute: Any? = null, onRouteConsumed: () -> Unit = {}) {
    AppShell(
        pendingRoute = pendingRoute,
        onRouteConsumed = onRouteConsumed,
        miniPlayer = { open -> PlayerMiniBar(onOpen = open) },
    )
}
