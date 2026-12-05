package app.unchuko.download

import app.unchuko.data.settings.DownloadSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map

/**
 * The one place that reacts to the Wi-Fi-only / while-charging settings (Downloads chips and Settings →
 * Downloads both just write the setting): on a real change, already queued/running work is re-enqueued with
 * the new constraints ([DownloadQueue.reapplyConstraints]). The first value is the startup state: no-op.
 */
class DownloadConstraintsSync(
    private val settings: Flow<DownloadSettings>,
    private val reapply: suspend () -> Unit,
) {
    /** Collects for as long as the caller's scope lives (app scope). */
    suspend fun run() {
        settings.map { it.wifiOnly to it.whileChargingOnly }
            .distinctUntilChanged()
            .drop(1)
            .collect {
                try {
                    reapply()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // Keep listening; the next change (or resume/retry) schedules with current settings.
                }
            }
    }
}
