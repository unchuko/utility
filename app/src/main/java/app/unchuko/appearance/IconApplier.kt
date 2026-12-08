package app.unchuko.appearance

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Switches the launcher alias to the saved icon only while the app is not in the foreground: some launchers
 * (HyperOS) close the app when its launcher component changes. Picking an icon only saves it; [register] applies
 * it when the process stops (ProcessLifecycleOwner ON_STOP, never on a rotation) and once at start, for a pick whose
 * process died before it stopped. Only the saved (last) choice is ever applied.
 */
class IconApplier(
    private val switcher: AppIconSwitcher,
    private val enabledAlias: () -> AppIcon?,
    private val savedIcon: suspend () -> AppIcon,
) {
    private val mutex = Mutex()

    /** Switches when the saved icon differs from the enabled alias (null = unknown state, repaired); true if it did. */
    suspend fun applyIfPending(): Boolean = mutex.withLock {
        val target = savedIcon()
        if (enabledAlias() == target) return@withLock false
        switcher.apply(target)
        true
    }

    /** Call on the main thread with the process lifecycle; applies once now and on every ON_STOP, in [scope]. */
    fun register(lifecycle: Lifecycle, scope: CoroutineScope) {
        scope.launch { runCatching { applyIfPending() } }
        lifecycle.addObserver(LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) scope.launch { runCatching { applyIfPending() } }
        })
    }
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
