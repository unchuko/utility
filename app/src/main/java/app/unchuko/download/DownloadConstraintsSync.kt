package app.unchuko.download

import app.unchuko.data.settings.DownloadSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** The two settings that become WorkManager constraints. */
data class ConstraintSettings(val wifiOnly: Boolean, val whileCharging: Boolean)

/**
 * Whether a settings change must restart already Running downloads: only when a constraint got stricter
 * (turned on) and isn't met right now (unknown counts as not met). Relaxing never interrupts a download, and a
 * stricter rule that is currently met lets the running download finish.
 */
fun mustRestartRunning(old: ConstraintSettings, new: ConstraintSettings, now: DeviceConditions): Boolean {
    val wifiTightened = !old.wifiOnly && new.wifiOnly && now.unmetered != true
    val chargingTightened = !old.whileCharging && new.whileCharging && now.charging != true
    return wifiTightened || chargingTightened
}

/**
 * The one place that reacts to the Wi-Fi-only / while-charging settings (Downloads chips and Settings →
 * Downloads both just write the setting). First value (app start): [reconcile] Queued work against it, which
 * also applies a change the process died before applying. Every real change after: [reapply].
 */
class DownloadConstraintsSync(
    private val settings: Flow<DownloadSettings>,
    private val conditions: suspend () -> DeviceConditions,
    private val reconcile: suspend () -> Unit,
    private val reapply: suspend (restartRunning: Boolean) -> Unit,
) {
    /** Collects for as long as the caller's scope lives (app scope). */
    suspend fun run() {
        var previous: ConstraintSettings? = null
        settings.map { ConstraintSettings(it.wifiOnly, it.whileChargingOnly) }
            .distinctUntilChanged()
            .collect { current ->
                val old = previous
                previous = current
                try {
                    if (old == null) reconcile() else reapply(mustRestartRunning(old, current, conditions()))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // Keep listening; the next change (or app start) reconciles with the current settings.
                }
            }
    }
}
