package app.unchuko.download

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import app.unchuko.data.dao.TaskDao
import app.unchuko.data.entities.DownloadTask
import app.unchuko.data.entities.TaskState
import app.unchuko.data.settings.DownloadSettings
import app.unchuko.engine.DownloadRequest
import app.unchuko.engine.MediaEngine
import app.unchuko.engine.model.MediaInfo
import app.unchuko.engine.siteKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Owns the task lifecycle. Pause/cancel always update the task row *before* stopping the work, so the
 * worker can tell a user stop from a failure.
 */
class DownloadQueue(
    private val context: Context,
    private val taskDao: TaskDao,
    private val settings: Flow<DownloadSettings>,
    private val engine: MediaEngine,
    private val stagingRoot: File = DownloadPaths.stagingRoot(context),
    private val workManager: () -> WorkManager = { WorkManager.getInstance(context) },
) : Enqueuer {
    override suspend fun enqueue(info: MediaInfo, request: DownloadRequest): Long {
        val id = taskDao.insert(
            DownloadTask(
                url = request.url,
                title = info.title,
                // Site *key* ("youtube.com"): vault/presets/folders are keyed by it. MediaInfo.site is a
                // display name ("YouTube"); display names are derived via siteDisplayName() for copy only.
                site = siteKey(request.url),
                thumbnailUrl = info.thumbnailUrl,
                uploader = info.uploader?.takeIf { it.isNotBlank() },
                requestJson = Json.encodeToString(DownloadRequest.serializer(), request.copy(cookiesPath = null)),
                state = TaskState.Queued,
                createdAt = System.currentTimeMillis(),
            )
        )
        schedule(id)
        return id
    }

    suspend fun pause(taskId: Long) {
        val task = taskDao.byId(taskId) ?: return
        if (task.state != TaskState.Queued && task.state != TaskState.Running) return
        taskDao.update(task.copy(state = TaskState.Paused, statusLine = DownloadWorker.PAUSED))
        stop(taskId)
    }

    suspend fun resume(taskId: Long) {
        val task = taskDao.byId(taskId) ?: return
        if (task.state != TaskState.Paused) return
        taskDao.update(task.copy(state = TaskState.Queued, statusLine = ""))
        schedule(taskId)
    }

    suspend fun retry(taskId: Long) {
        val task = taskDao.byId(taskId) ?: return
        if (task.state != TaskState.Failed) return
        // Final kinds (removed, DRM) can't succeed: refuse here too, not only in the UI.
        val kind = task.errorKind?.let { name -> runCatching { app.unchuko.engine.DownloadErrorKind.valueOf(name) }.getOrNull() }
        if (!ErrorCopy.canRetry(kind)) return
        taskDao.update(task.copy(state = TaskState.Queued, errorKind = null, errorDetail = null, statusLine = ""))
        schedule(taskId)
    }

    suspend fun cancel(taskId: Long) {
        taskDao.delete(taskId)
        stop(taskId)
        DownloadPaths.stagingDir(stagingRoot, taskId).deleteRecursively()
    }

    suspend fun pauseAll() {
        taskDao.observeAll().first()
            .filter { it.state == TaskState.Queued || it.state == TaskState.Running }
            .forEach { pause(it.id) }
    }

    /**
     * Requeues every Paused task through [resume] (current Wi-Fi/charging constraints), requeuing the oldest
     * first; which one actually starts first is up to WorkManager, and the worker's download slots still cap
     * concurrency. Covers the same tasks [pauseAll] does (hidden ones too). Failed tasks are left alone.
     */
    suspend fun resumeAll() {
        taskDao.observeAll().first()
            .filter { it.state == TaskState.Paused }
            .sortedWith(compareBy({ it.createdAt }, { it.id }))
            .forEach { resume(it.id) }
    }

    /**
     * The Wi-Fi-only / while-charging settings changed ([DownloadConstraintsSync]). Work keeps the constraints it
     * was enqueued with, so:
     * - Queued tasks are re-enqueued (REPLACE) with the current constraints, unless their work already has them.
     * - Running tasks are restarted only when [restartRunning] (a constraint got stricter and isn't met right
     *   now): Running → Queued in the DB first (as [pause] does) so the old worker's exit paths see a requeue,
     *   not a failure, then REPLACE. Cancelling the old worker kills its yt-dlp process (DownloadWorker); the
     *   staging dir is kept, so the new run `--continue`s. A relaxed setting never interrupts a download.
     * Paused/Failed/Done are left alone.
     */
    suspend fun reapplyConstraints(restartRunning: Boolean) {
        val s = settings.first()
        val rows = taskDao.observeAll().first().sortedWith(compareBy({ it.createdAt }, { it.id }))
        rows.filter { it.state == TaskState.Queued }.forEach { reconcile(it.id, s) }
        if (restartRunning) rows.filter { it.state == TaskState.Running }.forEach { restart(it.id, s) }
    }

    /**
     * Startup: Queued rows whose work lacks the current constraints (a change the process died before applying)
     * or has no unfinished work at all are re-enqueued. Rows that already match are left alone. Also the replug /
     * back-on-Wi-Fi path ([ConstraintWatcher]): rows the start gate deferred have no unfinished work, so they
     * get fresh work and start promptly.
     */
    suspend fun reconcileQueued() = reapplyConstraints(restartRunning = false)

    /** One task, e.g. after the system stopped it: re-enqueue if Queued with outdated (or no) work. */
    suspend fun reconcile(taskId: Long) = reconcile(taskId, settings.first())

    private suspend fun reconcile(taskId: Long, s: DownloadSettings) {
        if (taskDao.byId(taskId)?.state != TaskState.Queued) return
        if (hasCurrentWork(taskId, s)) return
        schedule(taskId, ExistingWorkPolicy.REPLACE, s)
    }

    /**
     * Pause-by-constraint ([ConstraintWatcher]): the phone was unplugged / left Wi-Fi while that rule is on, and
     * WorkManager doesn't stop a running worker for it (no charging constraint at all; on some devices not even
     * for the network). Each of [taskIds] still Running goes through the same requeue + REPLACE as
     * [reapplyConstraints], even when its work already carries the current constraints: the old worker is
     * cancelled (killing yt-dlp, keeping the partial file), and the replacement stops at the worker's start
     * gate, leaving the row Queued "Waiting for charging" / "Waiting for Wi-Fi" until [reconcileQueued].
     * Returns the ids actually requeued.
     */
    suspend fun requeueRunningForConstraints(taskIds: Collection<Long>): List<Long> {
        val s = settings.first()
        return taskIds.sorted().filter { restart(it, s, force = true) }
    }

    private suspend fun restart(taskId: Long, s: DownloadSettings, force: Boolean = false): Boolean {
        if (!force && hasCurrentWork(taskId, s)) return false
        // Settings were read up front, so the only thing between requeue and REPLACE is the enqueue call.
        if (taskDao.requeueIfRunning(taskId) == 0) return false
        try {
            schedule(taskId, ExistingWorkPolicy.REPLACE, s)
        } catch (e: Exception) {
            taskDao.markRunningIfQueued(taskId) // the old work is still running: don't strand a Queued row
            throw e
        }
        return true
    }

    /** True if the task has unfinished work and all of it carries the constraints for [s]. */
    private suspend fun hasCurrentWork(taskId: Long, s: DownloadSettings): Boolean {
        val want = constraintsFor(s)
        val active = withContext(Dispatchers.IO) {
            workManager().getWorkInfosForUniqueWork(DownloadWorker.uniqueName(taskId)).get()
        }.filterNot { it.state.isFinished }
        return active.isNotEmpty() && active.all { it.constraints == want }
    }

    private fun stop(taskId: Long) {
        workManager().cancelUniqueWork(DownloadWorker.uniqueName(taskId))
        engine.cancel(DownloadWorker.taskKey(taskId))
    }

    private suspend fun schedule(
        taskId: Long,
        policy: ExistingWorkPolicy = ExistingWorkPolicy.KEEP,
        s: DownloadSettings? = null,
    ) {
        val work = OneTimeWorkRequestBuilder<DownloadWorker>()
            .setInputData(workDataOf(DownloadWorker.KEY_TASK_ID to taskId))
            .setConstraints(constraintsFor(s ?: settings.first()))
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .addTag(TAG)
            .build()
        workManager().enqueueUniqueWork(DownloadWorker.uniqueName(taskId), policy, work)
    }

    private fun constraintsFor(s: DownloadSettings) = Constraints.Builder()
        .setRequiredNetworkType(if (s.wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
        // No setRequiresCharging: WorkManager's "charging" is the battery status (false while plugged in at 80 %
        // battery protection, and seen going stale on HyperOS). While charging = plugged in, enforced by the
        // app: the worker's start gate and ConstraintWatcher.
        .build()

    companion object {
        const val TAG = "download"
    }
}
