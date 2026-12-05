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
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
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
     * Re-enqueues every Queued/Running task with the *current* Wi-Fi/charging constraints (work already
     * scheduled keeps the constraints it was enqueued with). Paused/Failed/Done are left alone.
     *
     * Order per task: Running → Queued in the DB first (as [pause] does), so the old worker's exit paths
     * (fail/onStopped) see a requeue, not a failure; then the yt-dlp process is killed so no duplicate
     * survives; then the unique work is REPLACEd. The staging dir is kept, so the new run `--continue`s.
     */
    suspend fun reapplyConstraints() {
        taskDao.observeAll().first()
            .filter { it.state == TaskState.Queued || it.state == TaskState.Running }
            .sortedWith(compareBy({ it.createdAt }, { it.id }))
            .forEach { requeue(it.id) }
    }

    private suspend fun requeue(taskId: Long) {
        val task = taskDao.byId(taskId) ?: return
        when (task.state) {
            TaskState.Running -> if (taskDao.requeueIfRunning(taskId) == 0) return
            TaskState.Queued -> Unit
            else -> return
        }
        engine.cancel(DownloadWorker.taskKey(taskId))
        schedule(taskId, ExistingWorkPolicy.REPLACE)
    }

    private fun stop(taskId: Long) {
        workManager().cancelUniqueWork(DownloadWorker.uniqueName(taskId))
        engine.cancel(DownloadWorker.taskKey(taskId))
    }

    private suspend fun schedule(taskId: Long, policy: ExistingWorkPolicy = ExistingWorkPolicy.KEEP) {
        val s = settings.first()
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(if (s.wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
            .setRequiresCharging(s.whileChargingOnly)
            .build()
        val work = OneTimeWorkRequestBuilder<DownloadWorker>()
            .setInputData(workDataOf(DownloadWorker.KEY_TASK_ID to taskId))
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .addTag(TAG)
            .build()
        workManager().enqueueUniqueWork(DownloadWorker.uniqueName(taskId), policy, work)
    }

    companion object {
        const val TAG = "download"
    }
}
