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
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import app.unchuko.data.settings.DownloadSettings
import app.unchuko.design.motion.UMotion
import app.unchuko.design.motion.sharedAxisX
import app.unchuko.lock.LockStatus
import app.unchuko.onboarding.MakeItYoursScreen
import app.unchuko.onboarding.OnboardingStage
import app.unchuko.onboarding.OnboardingTips
import app.unchuko.onboarding.TipsController
import app.unchuko.onboarding.WelcomeContent
import app.unchuko.onboarding.onboardingStage
import app.unchuko.onboarding.writeOrIgnore
import org.koin.compose.koinInject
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
        /** With a login route: the shared link to reopen in the format sheet once signed in. */
        const val EXTRA_RESUME_URL = "resume_url"
        private const val STATE_LAUNCHED_BY_LINK = "launched_by_link"
    }

    private var launchedByLink = false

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
        // Only the onboarding fields, so other download-setting changes don't recompose the root.
        val downloadsState = settings.downloads
            .map {
                DownloadSettings(
                    onboarded = it.onboarded,
                    onboardingStep = it.onboardingStep,
                    appearanceOffered = it.appearanceOffered,
                )
            }
            .distinctUntilChanged()
            .stateIn(lifecycleScope, SharingStarted.Eagerly, null)
        splash.setKeepOnScreenCondition { !shellReady(themeState.value, downloadsState.value?.onboarded) }
        syncSplashIcon()
        // On recreation the route was already opened; the restored back stack has it.
        if (savedInstanceState == null) pendingRoute = externalRoute(intent)
        // A deep-link launch doesn't start the tips (they wait for a normal launch).
        launchedByLink = savedInstanceState?.getBoolean(STATE_LAUNCHED_BY_LINK) ?: (pendingRoute != null)
        setContent {
            val loadedTheme by themeState.collectAsStateWithLifecycle()
            val downloads by downloadsState.collectAsStateWithLifecycle()
            val theme = loadedTheme
            val loadedDownloads = downloads
            // Render nothing until both are loaded (the splash covers this).
            if (theme == null || loadedDownloads == null || !shellReady(theme, loadedDownloads.onboarded)) return@setContent
            UnchukoTheme(mode = theme.mode, accent = theme.accent, highContrast = theme.highContrast) {
                val lockStatus by lock.status.collectAsStateWithLifecycle()
                LockGate(lock) {
                    // Welcome → Make it yours → shell; a pending deep link waits until onboarding is done.
                    OnboardingHost(
                        loadedDownloads,
                        update = { settings.updateDownloads(it) },
                        launchedByLink = launchedByLink,
                    ) {
                        CompositionLocalProvider(LocalResumeGeneration provides resumeGeneration) {
                            // A deep link (login / cookie import) waits behind the lock until it is unlocked.
                            UnchukoRoot(
                                pendingRoute = routeWhenUnlocked(pendingRoute, lockStatus),
                                onRouteConsumed = { pendingRoute = null },
                                tipsAllowed = lockStatus == LockStatus.Unlocked && !launchedByLink,
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(STATE_LAUNCHED_BY_LINK, launchedByLink)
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

    /** API 33+: the next launch's system splash shows the chosen app icon (kept in sync as it changes). */
    private fun syncSplashIcon() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        lifecycleScope.launch {
            settings.theme.map { AppIcon.fromKey(it.appIcon) }.distinctUntilChanged().collect { icon ->
                splashScreen.setSplashScreenTheme(icon.splashTheme)
            }
        }
    }

    /** API 31+: keep the window's auto-enter flag + aspect in sync with the video screen. */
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
        externalRoute(intent)?.let { pendingRoute = it }
    }

    private fun externalRoute(intent: Intent?): Any? =
        parseExternalRoute(intent?.getStringExtra(EXTRA_ROUTE), intent?.getStringExtra(EXTRA_RESUME_URL))
}

/** The UI (and splash dismissal) waits for both the saved theme and the onboarding flag. */
fun shellReady(theme: ThemeSettings?, onboarded: Boolean?): Boolean = theme != null && onboarded != null

/**
 * Shows the first-run screen for [settings] (see [onboardingStage]) or [shell], moving between them with a
 * shared-axis X transition ([UMotion.OnboardingAxisMillis]; instant with "Remove animations").
 * Get Started → step appearance; Back on Make it yours → step welcome; Continue/Skip → onboarded + offered.
 * A user who onboarded before Make it yours existed gets it once (not on a [launchedByLink] launch): it opens on
 * their current look, Skip keeps it, and Back acts as Skip (there is no Welcome behind it).
 */
@Composable
fun OnboardingHost(
    settings: DownloadSettings,
    update: suspend ((DownloadSettings) -> DownloadSettings) -> Unit,
    launchedByLink: Boolean = false,
    makeItYours: @Composable (onDone: () -> Unit, onBack: () -> Unit, keepCurrentOnSkip: Boolean) -> Unit =
        { onDone, onBack, keepCurrentOnSkip ->
            MakeItYoursScreen(onDone = onDone, onBack = onBack, keepCurrentOnSkip = keepCurrentOnSkip)
        },
    shell: @Composable () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val reduced = UnchukoTheme.reducedMotion
    // If a write fails (DataStore I/O), move on anyway for this session: onboarding never blocks reaching Home.
    var fallback by remember { mutableStateOf<OnboardingStage?>(null) }
    fun save(next: OnboardingStage, transform: (DownloadSettings) -> DownloadSettings) {
        scope.launch { fallback = if (writeOrIgnore { update(transform) }) null else next }
    }
    val offered: () -> Unit = { save(OnboardingStage.Shell) { it.copy(appearanceOffered = true) } }
    AnimatedContent(
        targetState = fallback ?: onboardingStage(settings, launchedByLink),
        transitionSpec = {
            sharedAxisX(
                forward = targetState.ordinal > initialState.ordinal,
                durationMillis = UMotion.OnboardingAxisMillis,
                reduced = reduced,
            )
        },
        label = "onboarding",
    ) { stage ->
        when (stage) {
            OnboardingStage.Welcome -> WelcomeContent(onGetStarted = {
                save(OnboardingStage.MakeItYours) { it.copy(onboardingStep = DownloadSettings.STEP_APPEARANCE) }
            })
            OnboardingStage.MakeItYours -> makeItYours(
                { save(OnboardingStage.Shell) { it.copy(onboarded = true, appearanceOffered = true) } },
                { save(OnboardingStage.Welcome) { it.copy(onboardingStep = DownloadSettings.STEP_WELCOME) } },
                false,
            )
            OnboardingStage.MakeItYoursUpdate -> makeItYours(offered, offered, true)
            OnboardingStage.Shell -> shell()
        }
    }
}

/**
 * The shell, plus the spotlight tips when due and [tipsAllowed] (unlocked, not a deep-link launch) and the
 * Home tab is showing. After the tips the runtime permissions are asked ([onboardingPermissions]).
 */
@Composable
fun UnchukoRoot(pendingRoute: Any? = null, onRouteConsumed: () -> Unit = {}, tipsAllowed: Boolean = false) {
    val tips = koinInject<TipsController>()
    var onHome by remember { mutableStateOf(false) }
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { }
    OnboardingTips(tips, allowed = tipsAllowed && onHome, requestPermissions = { permissions.launch(it) }) {
        AppShell(
            pendingRoute = pendingRoute,
            onRouteConsumed = onRouteConsumed,
            miniPlayer = { open -> PlayerMiniBar(onOpen = open) },
            onHomeShown = { onHome = it },
        )
    }
}
