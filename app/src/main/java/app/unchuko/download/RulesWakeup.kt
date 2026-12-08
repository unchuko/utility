package app.unchuko.download

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.unchuko.data.entities.TaskState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/**
 * Wakes the app up to retry downloads the worker's start gate deferred. A deferred row has no work left, and
 * once no worker runs the process gets frozen or killed, so the [ConstraintWatcher] can't see the replug /
 * Wi-Fi coming back (no manifest receiver for those on API 26+). Two app-wide one-off works, both running
 * [RulesWakeupWorker] (DB reads plus enqueueing, never yt-dlp; downloads still pass the gate):
 * - [WAKEUP]: after ~1 min, with WorkManager's own charging / unmetered constraint as a wake-up *hint* for
 *   the unmet rule (the system's "charging" fires on almost every real replug). If that hint is stale-true
 *   while unplugged, the worst case is one cheap job a minute that sees the rule still unmet and re-arms.
 * - [BACKSTOP]: after ~20 min with no device constraint, for a replug at an 80 % battery-protection hold
 *   where the system never reports "charging".
 * Re-armed only while Queued rows wait on an unmet rule. Never cancelled (no cancel-vs-arm race): one that
 * fires with nothing Queued just returns. Tagged [TAG], not [DownloadQueue.TAG], so nothing counts them as
 * downloads. The reconcile also heals a Queued row that lost its work in a pause → resume race.
 */
object RulesWakeup {
    const val WAKEUP = "download-rules-wakeup"
    const val BACKSTOP = "download-rules-backstop"
    const val TAG = "download-rules"
    const val WAKEUP_DELAY_MIN = 1L
    const val BACKSTOP_DELAY_MIN = 20L

    /** Process-wide: concurrent deferrals must not each append a successor to a running wake-up. */
    private val armLock = Mutex()

    /**
     * Arms both, keeping one that is already pending (KEEP). Unlike plain KEEP, one that is *running* right now
     * doesn't count: it may be what started this deferred run (or is re-arming itself), so one successor is
     * appended after it. Serialized, and each enqueue completes before the next check.
     */
    suspend fun arm(workManager: WorkManager, unmet: UnmetRules) {
        if (!unmet.any) return
        val hint = Constraints.Builder()
            .setRequiresCharging(unmet.charging)
            .setRequiredNetworkType(if (unmet.wifi) NetworkType.UNMETERED else NetworkType.NOT_REQUIRED)
            .build()
        armLock.withLock {
            enqueue(workManager, WAKEUP, WAKEUP_DELAY_MIN, hint)
            enqueue(workManager, BACKSTOP, BACKSTOP_DELAY_MIN, Constraints.Builder().build())
        }
    }

    private suspend fun enqueue(workManager: WorkManager, name: String, delayMin: Long, constraints: Constraints) =
        withContext(Dispatchers.IO) {
            val infos = workManager.getWorkInfosForUniqueWork(name).get()
            if (infos.any { it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.BLOCKED }) {
                return@withContext
            }
            val running = infos.any { it.state == WorkInfo.State.RUNNING }
            val work = OneTimeWorkRequestBuilder<RulesWakeupWorker>()
                .setInitialDelay(delayMin, TimeUnit.MINUTES)
                .setConstraints(constraints)
                .addTag(TAG)
                .build()
            workManager.enqueueUniqueWork(
                name,
                if (running) ExistingWorkPolicy.APPEND_OR_REPLACE else ExistingWorkPolicy.KEEP,
                work,
            ).result.get()
            Unit
        }
}

/**
 * The body of [RulesWakeup.WAKEUP] / [RulesWakeup.BACKSTOP], no retry. Nothing Queued: return (don't re-arm).
 * A rule still known unmet: just re-arm, instead of a reconcile that would start N download jobs which only
 * defer again. Otherwise (met, or unknown): [DownloadQueue.reconcileQueued], and the downloads pass the gate.
 */
class RulesWakeupWorker(
    context: Context,
    params: WorkerParameters,
    private val deps: DownloadDeps,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        try {
            if (deps.taskDao.observeAll().first().none { it.state == TaskState.Queued }) return Result.success()
            val unmet = UnmetRules.of(deps.settings(), deps.deviceNow())
            if (unmet.any) deps.onDeferred(unmet) else deps.reconcileQueued()
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            // Nothing to retry here: the next deferral or app start reconciles again.
        }
        return Result.success()
    }
}
