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
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.withContext

/**
 * App-side enforcement of While charging (= plugged in, not a WorkManager constraint at all) and Wi-Fi only
 * for downloads that are already running; the worker's start gate covers starting. While any task is Queued
 * or Running (the download worker's foreground service keeps the process alive then) this watches the device:
 * - A rule on in settings and known unmet for the grace period ([CHARGING_GRACE_MS] unplugged,
 *   [WIFI_GRACE_MS] off Wi-Fi; a loose cable / Wi-Fi hand-over doesn't count): every Running task is
 *   force-requeued ([pauseRunning] = [DownloadQueue.requeueRunningForConstraints]), which kills yt-dlp and
 *   keeps the partial file; the replacement stops at the start gate. A task that goes Running again in the
 *   same episode is forced again, at most [MAX_FORCED_PER_EPISODE] times, then left alone with a log line.
 * - Met again for [CHARGING_GRACE_MS]: [reconcile] gives every Queued row without runnable work (the ones the
 *   gate deferred) fresh work, so they start promptly; the episode's counts reset.
 * Unknown (null) conditions never pause anything. A failing flow is logged and the watch restarts.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ConstraintWatcher(
    private val settings: Flow<DownloadSettings>,
    private val tasks: Flow<List<DownloadTask>>,
    private val conditions: Flow<DeviceConditions>,
    private val pauseRunning: suspend (taskIds: List<Long>) -> List<Long>,
    private val reconcile: suspend () -> Unit,
    private val log: (String, Throwable?) -> Unit = { msg, e -> Log.w(DownloadWorker.LOG_TAG, msg, e) },
) {
    /** Collects for as long as the caller's scope lives (app scope). */
    suspend fun run() {
        while (true) {
            try {
                tasks.map { list -> list.any { it.state == TaskState.Queued || it.state == TaskState.Running } }
                    .distinctUntilChanged()
                    .collectLatest { active -> if (active) watch() } // device receivers only while downloads exist
                return // the task flow ended (only in tests)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log("constraint watcher failed; restarting", e)
                delay(RESTART_DELAY_MS)
            }
        }
    }

    private suspend fun watch() {
        val forced = mutableMapOf<Long, Int>() // this unplug / off-Wi-Fi episode
        val givenUp = mutableSetOf<Long>()
        var now = DeviceConditions(null, null)
        val runningIds = tasks.map { list -> list.filter { it.state == TaskState.Running }.map { it.id } }
            .distinctUntilChanged()
        combine(settings, conditions.onEach { now = it }, UnmetRules::of)
            .distinctUntilChanged()
            .collectLatest { unmet ->
                if (!unmet.any) {
                    delay(CHARGING_GRACE_MS) // replug debounce; cancelled if unplugged again first
                    forced.clear()
                    givenUp.clear()
                    safely("reconcile") { reconcile() }
                    return@collectLatest
                }
                delay(if (unmet.charging) CHARGING_GRACE_MS else WIFI_GRACE_MS) // cancelled if met again first
                runningIds.collect { ids ->
                    val toForce = ids.filter { id ->
                        val allowed = (forced[id] ?: 0) < MAX_FORCED_PER_EPISODE
                        if (!allowed && givenUp.add(id)) {
                            log("task $id forced requeue cap reached, leaving it kind=${unmet.kind} ${now.describe()}", null)
                        }
                        allowed
                    }
                    if (toForce.isEmpty()) return@collect
                    toForce.forEach { forced[it] = (forced[it] ?: 0) + 1 } // counted even if the charger returns now
                    // Finish a started requeue even if the charger comes back meanwhile; the met branch follows.
                    withContext(NonCancellable) {
                        safely("pause") {
                            pauseRunning(toForce).forEach { id ->
                                log("task $id forced requeue kind=${unmet.kind} ${now.describe()}", null)
                            }
                        }
                    }
                }
            }
    }

    private suspend fun safely(what: String, block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log("constraint watcher: $what failed", e) // the next change retries
        }
    }

    companion object {
        const val CHARGING_GRACE_MS = 3_000L
        /** Longer: a Wi-Fi to Wi-Fi hand-over falls back to mobile data for a few seconds. */
        const val WIFI_GRACE_MS = 10_000L
        const val MAX_FORCED_PER_EPISODE = 3
        private const val RESTART_DELAY_MS = 5_000L
    }
}
