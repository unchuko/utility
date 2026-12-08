package app.unchuko.appearance

import android.app.ActivityManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.util.Log
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.coroutines.cancellation.CancellationException

private const val LOG_TAG = "IconApplier"

/**
 * Switches the launcher alias to the saved icon only after the user has left the app: some launchers (HyperOS)
 * close the app when its launcher component changes. Picking an icon only saves it; [register] applies it at
 * ProcessLifecycleOwner ON_STOP (never on a rotation). Never at app start: the start may be the user opening the
 * app from the old alias, so a pick whose process died first (or a repair) waits for the next stop.
 * Never on ON_PAUSE either: an activity in picture-in-picture is only paused, not stopped (IconApplierTest
 * `switchesOnlyWhenTheAppStops` guards this).
 * A stop is skipped, and the switch retried at the next one, while our task shows another app's activity (folder
 * picker, share target, system settings: [foregroundElsewhere]) or while playback or a download runs ([busy]).
 * Until then the splash (MainActivity.syncSplashIcon, from the saved icon) can already show the new icon.
 */
class IconApplier(
    private val switcher: AppIconSwitcher,
    private val enabledAlias: () -> AppIcon?,
    private val savedIcon: suspend () -> AppIcon,
    private val foregroundElsewhere: () -> Boolean = { false },
    private val busy: suspend () -> Boolean = { false },
    private val logFailure: (Exception) -> Unit = { Log.w(LOG_TAG, "icon switch failed, retried at the next stop", it) },
) {
    private val mutex = Mutex()

    /** Switches when the saved icon differs from the enabled alias (null = unknown state, repaired); true if it did. */
    suspend fun applyIfPending(): Boolean = mutex.withLock {
        val target = savedIcon()
        if (enabledAlias() == target) return@withLock false
        switcher.apply(target)
        true
    }

    /** The ON_STOP path: [applyIfPending] unless the user is still in a flow we started or work is running. */
    suspend fun applyOnStop(): Boolean {
        if (foregroundElsewhere() || busy()) return false
        return applyIfPending()
    }

    /** Call on the main thread with the process lifecycle; applies on every ON_STOP (only), in [scope]. */
    fun register(lifecycle: Lifecycle, scope: CoroutineScope) {
        lifecycle.addObserver(LifecycleEventObserver { _, event ->
            if (event != Lifecycle.Event.ON_STOP) return@LifecycleEventObserver
            scope.launch {
                try {
                    applyOnStop()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    logFailure(e)
                }
            }
        })
    }
}

/** Our task's top activity belongs to another package (SAF picker, share target, system settings screen). */
fun taskShowsOtherApp(context: Context): Boolean = try {
    context.getSystemService(ActivityManager::class.java)?.appTasks.orEmpty().any { task ->
        val top = task.taskInfo?.topActivity?.packageName
        top != null && top != context.packageName
    }
} catch (e: RuntimeException) {
    Log.w(LOG_TAG, "task check failed", e)
    false
}

/**
 * The icon whose launcher alias is enabled (the legacy LauncherLight counts as Light), from the component states
 * with the manifest default as fallback. Null when none or more than one launcher alias is enabled.
 */
fun enabledLauncherIcon(context: Context): AppIcon? {
    val pm = context.packageManager
    fun enabled(alias: String): Boolean {
        val name = ComponentName(context.packageName, alias)
        return when (pm.getComponentEnabledSetting(name)) {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
            PackageManager.COMPONENT_ENABLED_STATE_DEFAULT ->
                runCatching { pm.getActivityInfo(name, PackageManager.MATCH_DISABLED_COMPONENTS).enabled }
                    .getOrDefault(false)
            else -> false
        }
    }
    val on = AppIcon.entries.filter { enabled(it.alias) } +
        LEGACY_LAUNCHER_ALIASES.filter { enabled(it) }.map { AppIcon.Light }
    return on.singleOrNull()
}
