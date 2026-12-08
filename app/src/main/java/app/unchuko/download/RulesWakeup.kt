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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/**
 * Wakes the app up to retry downloads the worker's start gate deferred. A deferred row has no work left, and
 * once no worker runs the process gets frozen or killed, so the [ConstraintWatcher] can't see the replug /
 * Wi-Fi coming back (no manifest receiver for those on API 26+). Two app-wide one-off works, both only running
 * [DownloadQueue.reconcileQueued] (DB reads plus enqueueing, never yt-dlp; downloads still pass the gate):
 * - [WAKEUP]: after ~1 min, with WorkManager's own charging / unmetered constraint as a wake-up *hint* for
 *   the unmet rule (the system's "charging" fires on almost every real replug). If that hint is stale-true
 *   while unplugged, the worst case is one cheap reconcile a minute: the gate defers again and re-arms it.
 * - [BACKSTOP]: after ~20 min with no device constraint, for a replug at an 80 % battery-protection hold
 *   where the system never reports "charging".
 * Re-armed only by another deferral; cancelled once no Queued rows remain ([DownloadQueue.reconcileQueued]).
 * The reconcile also heals a Queued row that lost its work in a pause → resume race with a deferring worker.
 */
object RulesWakeup {
    const val WAKEUP = "download-rules-wakeup"
    const val BACKSTOP = "download-rules-backstop"
    const val WAKEUP_DELAY_MIN = 1L
    const val BACKSTOP_DELAY_MIN = 20L

    /**
     * Arms both, keeping one that is already pending (KEEP). Unlike plain KEEP, one that is *running* right now
     * doesn't count: its reconcile may be what started this deferred run, so a fresh one is appended after it.
     */
    suspend fun arm(workManager: WorkManager, unmet: UnmetRules) {
        if (!unmet.any) return
        val hint = Constraints.Builder()
            .setRequiresCharging(unmet.charging)
            .setRequiredNetworkType(if (unmet.wifi) NetworkType.UNMETERED else NetworkType.NOT_REQUIRED)
            .build()
        enqueue(workManager, WAKEUP, WAKEUP_DELAY_MIN, hint)
        enqueue(workManager, BACKSTOP, BACKSTOP_DELAY_MIN, Constraints.Builder().build())
    }

    fun cancel(workManager: WorkManager) {
        workManager.cancelUniqueWork(WAKEUP)
        workManager.cancelUniqueWork(BACKSTOP)
    }

    private suspend fun enqueue(workManager: WorkManager, name: String, delayMin: Long, constraints: Constraints) {
        val infos = withContext(Dispatchers.IO) { workManager.getWorkInfosForUniqueWork(name).get() }
        if (infos.any { it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.BLOCKED }) return
        val running = infos.any { it.state == WorkInfo.State.RUNNING }
        val work = OneTimeWorkRequestBuilder<RulesWakeupWorker>()
            .setInitialDelay(delayMin, TimeUnit.MINUTES)
            .setConstraints(constraints)
            .addTag(DownloadQueue.TAG)
            .build()
        workManager.enqueueUniqueWork(
            name,
            if (running) ExistingWorkPolicy.APPEND_OR_REPLACE else ExistingWorkPolicy.KEEP,
            work,
        )
    }
}

/** The body of [RulesWakeup.WAKEUP] / [RulesWakeup.BACKSTOP]: reconcile Queued rows, nothing else, no retry. */
class RulesWakeupWorker(
    context: Context,
    params: WorkerParameters,
    private val reconcileQueued: suspend () -> Unit,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        try {
            reconcileQueued()
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            // Nothing to retry here: the next deferral or app start reconciles again.
        }
        return Result.success()
    }
}
