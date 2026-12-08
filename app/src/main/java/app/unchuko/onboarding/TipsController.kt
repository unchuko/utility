package app.unchuko.onboarding

import android.Manifest
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.unchuko.data.settings.DownloadSettings
import app.unchuko.data.settings.SettingsStore
import app.unchuko.design.components.SpotlightHost
import app.unchuko.design.components.SpotlightStep
import app.unchuko.design.components.rememberSpotlightState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlin.coroutines.cancellation.CancellationException

/**
 * Runs an onboarding settings write; a failure (DataStore I/O) is swallowed and reported as false, so onboarding
 * never crashes and always falls through to Home. Cancellation still propagates.
 */
internal suspend fun writeOrIgnore(write: suspend () -> Unit): Boolean = try {
    write()
    true
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    false
}

/** Spotlight target ids (Modifier.spotlightTarget) on Home and the tab bar. */
const val TIP_HOME_PASTE = "home.paste"
const val TIP_LIBRARY = "tab.library"
const val TIP_DOWNLOADS = "tab.downloads"
const val TIP_SETTINGS = "tab.settings"
val ALL_TIP_TARGETS = listOf(TIP_HOME_PASTE, TIP_LIBRARY, TIP_DOWNLOADS, TIP_SETTINGS)

const val PERMISSION_REASON = "Get a notification when a download finishes."

/** The four tips; the last one carries the notification reason when that permission is asked right after. */
fun tipSteps(askNotifications: Boolean = Manifest.permission.POST_NOTIFICATIONS in onboardingPermissions()): List<SpotlightStep> =
    listOf(
        SpotlightStep(TIP_HOME_PASTE, "Paste or share a link here."),
        SpotlightStep(TIP_LIBRARY, "Your downloads live here."),
        SpotlightStep(TIP_DOWNLOADS, "Track progress and failures here."),
        SpotlightStep(
            TIP_SETTINGS,
            if (askNotifications) "Themes, Wi-Fi only and more.\n\n$PERMISSION_REASON" else "Themes, Wi-Fi only and more.",
        ),
    )

/**
 * Spotlight tips progress: shown to onboarded users until finished or skipped (new installs after Make it yours,
 * 1.1.0 users once after the update); Settings → About → "Show tips again" replays them.
 */
class TipsController internal constructor(
    downloads: Flow<DownloadSettings>,
    private val update: suspend ((DownloadSettings) -> DownloadSettings) -> Unit,
) {
    constructor(settings: SettingsStore) : this(settings.downloads, { settings.updateDownloads(it) })

    val shouldShowTips: Flow<Boolean> = downloads.map { it.onboarded && !it.tipsDone }.distinctUntilChanged()

    /**
     * True while the running tour came from "Show tips again": tips only, no permission reason or request (a
     * second prompt after a denial could make it permanent). In memory: after a restart it's a normal tour again.
     */
    @Volatile
    var replaying: Boolean = false
        private set

    /** A failed write (DataStore I/O) is ignored: the tips must never crash or block the app. */
    suspend fun markDone() {
        writeOrIgnore { update { it.copy(tipsDone = true) } }
    }

    suspend fun replay() {
        replaying = true
        writeOrIgnore { update { it.copy(tipsDone = false) } }
    }

    /** Tips finished or skipped: never again (until replayed), then the runtime permissions unless replayed. */
    suspend fun finish(permissions: Array<String>, request: (Array<String>) -> Unit) {
        val replayed = replaying
        replaying = false
        markDone()
        if (!replayed && permissions.isNotEmpty()) request(permissions)
    }
}

/**
 * Runs the tips over [content] (which holds the spotlight targets) while [controller] says so and [allowed]
 * (Home tab current, unlocked, not opened by a deep link). Leaving [allowed] drops the tour; it restarts at
 * step 1 next time, as it does after a restart until Done or Skip.
 */
@Composable
fun OnboardingTips(
    controller: TipsController,
    allowed: Boolean,
    requestPermissions: (Array<String>) -> Unit,
    permissions: Array<String> = onboardingPermissions(),
    content: @Composable () -> Unit,
) {
    val pending by controller.shouldShowTips.collectAsStateWithLifecycle(initialValue = false)
    val scope = rememberCoroutineScope()
    val running = pending && allowed
    // Fixed when a tour starts (a replay carries no permission reason); finish() clearing the flag doesn't restart it.
    val steps = remember(running, permissions) {
        tipSteps(askNotifications = !controller.replaying && Manifest.permission.POST_NOTIFICATIONS in permissions)
    }
    val state = if (running) rememberSpotlightState(steps) else null
    SpotlightHost(
        state = state,
        onFinished = { scope.launch { controller.finish(permissions, requestPermissions) } },
        content = content,
    )
}
