package app.unchuko.download

import android.util.Log
import app.unchuko.data.entities.DownloadTask
import app.unchuko.data.entities.TaskState
import app.unchuko.data.settings.DownloadSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/**
 * App-side enforcement of While charging / Wi-Fi only for downloads that are already running. WorkManager's
 * constraints decide when work *starts*, but some devices (seen on HyperOS) don't stop a running foreground
 * worker when the charger is unplugged. So, while any task is Queued or Running (the download worker's
 * foreground service keeps the process alive then), this watches the device and, once a rule on in settings
 * has been unmet for [graceMs] (a loose cable / Wi-Fi hand-over blip doesn't count), calls [pauseRunning]
 * for every Running task ([DownloadQueue.requeueRunningForConstraints]): requeue + REPLACE, which kills
 * yt-dlp and keeps the partial file. A task that starts while the rule is still unmet (a slot freed up) is
 * paused the same way. When the rule is met again, WorkManager starts the work; [reconcile] makes sure every
 * Queued row has work. Unknown (null) conditions never pause anything.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ConstraintWatcher(
    private val settings: Flow<DownloadSettings>,
    private val tasks: Flow<List<DownloadTask>>,
    private val conditions: Flow<DeviceConditions>,
    private val pauseRunning: suspend () -> Unit,
    private val reconcile: suspend () -> Unit,
    private val graceMs: Long = GRACE_MS,
) {
    /** Collects for as long as the caller's scope lives (app scope). */
    suspend fun run() {
        tasks.map { list -> list.any { it.state == TaskState.Queued || it.state == TaskState.Running } }
            .distinctUntilChanged()
            .collectLatest { active -> if (active) watch() } // device receivers only while downloads exist
    }

    private suspend fun watch() {
        var paused = false
        val runningIds = tasks.map { list -> list.filter { it.state == TaskState.Running }.map { it.id }.toSet() }
            .distinctUntilChanged()
        combine(settings, conditions, ::isUnmet)
            .distinctUntilChanged()
            .collectLatest { unmet ->
                if (!unmet) {
                    if (paused) {
                        paused = false
                        safely("reconcile") { reconcile() }
                    }
                    return@collectLatest
                }
                delay(graceMs) // cancelled by collectLatest if the rule is met again first
                runningIds.collect { ids ->
                    if (ids.isEmpty()) return@collect
                    // Finish a started pause even if the charger comes back meanwhile; the met branch follows.
                    withContext(NonCancellable) { safely("pause") { pauseRunning() } }
                    paused = true
                }
            }
    }

    private suspend fun safely(what: String, block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(DownloadWorker.LOG_TAG, "constraint watcher: $what failed", e) // next change retries
        }
    }

    companion object {
        const val GRACE_MS = 3_000L

        fun isUnmet(s: DownloadSettings, now: DeviceConditions): Boolean =
            (s.whileChargingOnly && now.charging == false) || (s.wifiOnly && now.unmetered == false)
    }
}
