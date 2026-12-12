package app.unchuko.download

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import app.unchuko.data.entities.DownloadTask
import app.unchuko.data.entities.LibraryItem
import app.unchuko.data.entities.TaskState
import app.unchuko.engine.DownloadErrorKind
import app.unchuko.engine.DownloadRequest
import app.unchuko.engine.EngineFailure
import app.unchuko.engine.ErrorDetail
import app.unchuko.engine.Selection
import app.unchuko.engine.siteDisplayName
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Downloads one [DownloadTask] (input key [KEY_TASK_ID]); unique work name [uniqueName].
 *
 * User pause/cancel is not a failure: [DownloadQueue] flips the task to Paused (or deletes it)
 * before stopping the work, and every exit path here re-reads the task and leaves it alone if so.
 */
class DownloadWorker(
    context: Context,
    params: WorkerParameters,
    private val deps: DownloadDeps,
) : CoroutineWorker(context, params) {

    private val notifications = DownloadNotifications(applicationContext)

    private data class Progress(val fraction: Float, val line: String)

    override suspend fun doWork(): Result {
        val taskId = inputData.getLong(KEY_TASK_ID, -1L)
        if (taskId < 0) return Result.failure()
        // A replacement run (DownloadQueue.reapplyConstraints) waits until the replaced worker has fully
        // exited: its stop path cancels the engine by task key and must not hit the new yt-dlp process.
        return taskLock(taskId).withLock { run(taskId) }
    }

    private suspend fun run(taskId: Long): Result {
        val task = deps.taskDao.byId(taskId) ?: return Result.success() // cancelled before we ran
        if (task.state == TaskState.Paused || task.state == TaskState.Done) return Result.success()
        if (deferredByRules(taskId)) return Result.success()

        val stored = try {
            Json.decodeFromString(DownloadRequest.serializer(), task.requestJson)
        } catch (e: IllegalArgumentException) { // SerializationException is a subclass
            val detail = ErrorDetail.format("Stored request unreadable: ${ErrorDetail.describe(e)}")
            logFailure(task, DownloadErrorKind.Unknown, detail)
            return markFailed(task, DownloadErrorKind.Unknown, detail)
        }
        // Stable staging dir + no cookies path => identical yt-dlp args on every re-run, so --continue resumes.
        val stagingDir = DownloadPaths.stagingDir(deps.stagingRoot, taskId).apply { mkdirs() }
        val request = stored.copy(
            outputDir = stagingDir.absolutePath,
            cookiesPath = null,
            cacheDir = stored.cacheDir ?: applicationContext.cacheDir.absolutePath
        )

        // Ruling R31: at most MAX_CONCURRENT downloads; the rest stay Queued ("Waiting").
        // R35: a waiting worker runs in the foreground (silent notification) so the system doesn't stop it.
        if (!deps.downloadSlots.tryAcquire()) {
            deps.taskDao.setProgress(taskId, task.progress, WAITING)
            showForeground(task.id, notifications.waiting(task.id, task.title))
            deps.downloadSlots.acquire()
        }
        try {
            return runWithSlot(taskId, stored, request)
        } finally {
            deps.downloadSlots.release()
        }
    }

    private suspend fun runWithSlot(taskId: Long, stored: DownloadRequest, request: DownloadRequest): Result {
        if (deferredByRules(taskId)) return Result.success() // unplugged while we waited for a slot
        // Conditional: a pause/cancel that landed since we read the row wins (0 rows → don't run).
        if (deps.taskDao.markRunningIfQueued(taskId) == 0) return Result.success()
        var running = deps.taskDao.byId(taskId) ?: return cleanupRemoved(taskId)
        if (running.statusLine == WAITING) {
            deps.taskDao.setProgress(taskId, running.progress, STARTING)
            running = running.copy(statusLine = STARTING)
        }
        showProgress(running, running.progress, running.statusLine)

        val outcome: kotlin.Result<String> = try {
            download(running, request)
        } catch (e: CancellationException) {
            withContext(NonCancellable) { onStopped(taskId) }
            throw e
        } catch (e: Exception) {
            kotlin.Result.failure(e)
        }

        return outcome.fold(
            onSuccess = { path ->
                // yt-dlp finished: publishing + the Done write must not be cut short by a stop/REPLACE landing
                // now (orphan MediaStore file, row left Queued, full re-download). Done wins over a requeue;
                // the replacement then sees Done and exits.
                withContext(NonCancellable) {
                    try {
                        complete(taskId, stored.selection, File(path))
                    } catch (e: Exception) {
                        fail(taskId, e)
                    }
                }
            },
            onFailure = { fail(taskId, it) },
        )
    }

    /**
     * Start gate, before yt-dlp and inside the task lock: While charging (= plugged in, which WorkManager doesn't
     * check) or Wi-Fi only is on and known unmet right now, so don't start. The row goes back to Queued "Waiting
     * for …" and the work ends (success, no retry): ConstraintWatcher re-enqueues it on replug / back on Wi-Fi,
     * or [RulesWakeup] does if the process is frozen or killed by then.
     * This is what stops a forced requeue on unplug from turning into a start → stop loop. Unknown → run.
     */
    private suspend fun deferredByRules(taskId: Long): Boolean {
        val now = deps.deviceNow()
        val unmet = UnmetRules.of(deps.settings(), now)
        val line = unmet.waitingLine ?: return false
        deps.taskDao.deferIfActive(taskId, line)
        Log.i(LOG_TAG, "task $taskId start deferred kind=${unmet.kind} ${now.describe()}")
        try {
            deps.onDeferred(unmet) // a wake-up for when the process is frozen or gone by the replug
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w(LOG_TAG, "task $taskId: arming the rules wake-up failed", e)
        }
        return true
    }

    /** Runs the engine; the progress callback only stores the latest value, a ticker persists it. */
    private suspend fun download(task: DownloadTask, request: DownloadRequest): kotlin.Result<String> =
        coroutineScope {
            deps.engineInit.ensureDownload()
            val latest = MutableStateFlow<Progress?>(null)
            val ticker = launch {
                latest.filterNotNull().collect { p ->
                    // Guarded: a last tick after a pause/requeue must not land on the Paused/Queued row.
                    if (deps.taskDao.setProgressIfRunning(task.id, p.fraction, p.line) == 0) return@collect
                    showProgress(task, p.fraction, p.line)
                    delay(PROGRESS_INTERVAL_MS) // StateFlow conflates: at most one write per interval
                }
            }
            val onProgress: (Float, String) -> Unit = { f, line -> latest.value = Progress(f, line) }
            val key = taskKey(task.id)
            // A stop (system, pause, REPLACE) cancels this scope but not a blocked yt-dlp call: kill the process
            // so it can't keep downloading under the old constraints. Runs inside the task lock, so it can
            // only ever hit this run's process.
            val finished = AtomicBoolean(false)
            val killer = launch(start = CoroutineStart.UNDISPATCHED) {
                try {
                    awaitCancellation()
                } finally {
                    if (!finished.get()) deps.engine.cancel(key)
                }
            }
            try {
                val cookieDomain = app.unchuko.engine.cookieDomainFor(task.site, deps.vault.domains())
                if (cookieDomain != null) {
                    deps.vault.withCookiesFile(setOf(cookieDomain), deps.cookiesTmpDir) { cookies ->
                        deps.engine.download(key, request.copy(cookiesPath = cookies.absolutePath), onProgress)
                    }
                } else {
                    deps.engine.download(key, request, onProgress)
                }
            } finally {
                finished.set(true)
                killer.cancel()
                ticker.cancel()
            }
        }

    private suspend fun complete(taskId: Long, selection: Selection, file: File): Result {
        val current = deps.taskDao.byId(taskId) ?: return cleanupRemoved(taskId)
        if (current.state == TaskState.Paused) return Result.success()

        // From the produced file, not the selection: Best on an audio-only site gives an .m4a (Music, audio MIME).
        val kind = withContext(Dispatchers.IO) { LibraryMapping.kindOf(selection, file, deps.hasVideoTrack) }
        val sizeBytes = file.length()
        val formatLabel = LibraryMapping.formatLabel(selection, file, kind)
        val mediaId = LibraryMapping.mediaId(file) ?: current.url
        val contentUri = deps.publisher.publish(file, kind, hidden = false)

        val itemId = deps.libraryDao.insert(
            LibraryItem(
                sourceUrl = current.url,
                mediaId = mediaId,
                title = current.title,
                uploader = current.uploader?.takeIf { it.isNotBlank() },
                site = current.site,
                kind = kind,
                contentUri = contentUri,
                thumbnailUri = current.thumbnailUrl,
                durationSec = null,
                sizeBytes = sizeBytes,
                formatLabel = formatLabel,
                addedAt = System.currentTimeMillis(),
            )
        )
        deps.taskDao.update(
            current.copy(
                state = TaskState.Done,
                progress = 1f,
                statusLine = SAVED,
                errorKind = null,
                errorDetail = null,
                libraryItemId = itemId,
            )
        )
        // Ruling R24: keep VTT sidecars for the video player (before the staging dir goes away).
        try {
            deps.subtitles?.moveFromStaging(file, itemId)
        } catch (e: IOException) {
            // Subtitles are optional; the download itself succeeded.
        }
        DownloadPaths.stagingDir(deps.stagingRoot, taskId).deleteRecursively()
        notifications.postSaved(taskId, current.title)
        return Result.success()
    }

    private suspend fun fail(taskId: Long, error: Throwable): Result {
        val current = deps.taskDao.byId(taskId) ?: return cleanupRemoved(taskId)
        if (current.state == TaskState.Paused || isStopped) {
            if (current.state == TaskState.Paused) deps.taskDao.update(current.copy(statusLine = PAUSED))
            return Result.success()
        }
        // We marked the row Running; Queued now means DownloadQueue.reapplyConstraints requeued it and killed
        // the process (the replacement work follows). Not a failure: leave the row Queued.
        if (current.state == TaskState.Queued) return Result.success()
        val kind = when {
            error is EngineFailure -> error.kind
            error is IOException && error.message.orEmpty().let { "ENOSPC" in it || "No space" in it } ->
                DownloadErrorKind.NoSpace
            else -> DownloadErrorKind.Unknown
        }
        val detail = ErrorDetail.of(error)
        logFailure(current, kind, detail)
        if (kind == DownloadErrorKind.Network && runAttemptCount + 1 < MAX_NETWORK_ATTEMPTS) {
            deps.taskDao.update(
                current.copy(
                    state = TaskState.Queued,
                    errorKind = null,
                    errorDetail = null,
                    statusLine = ErrorCopy.statusLine(kind, siteDisplayName(current.site)),
                )
            )
            return Result.retry()
        }
        // NeedsLogin, Unsupported and the rest are never retried automatically.
        return markFailed(current, kind, detail)
    }

    private suspend fun markFailed(task: DownloadTask, kind: DownloadErrorKind, detail: String): Result {
        deps.taskDao.update(
            task.copy(
                state = TaskState.Failed,
                errorKind = kind.name,
                // Vault items never show it, and it can name the file (title): don't keep it.
                errorDetail = if (task.isHidden) null else detail,
                statusLine = ErrorCopy.finalStatusLine(kind, siteDisplayName(task.site)),
            )
        )
        return Result.failure()
    }

    /**
     * [detail] is already tailed and redacted ([ErrorDetail]); cookie files are never read here. Log.w ships in
     * release builds, so a vault (hidden) task logs only its id and kind.
     */
    private fun logFailure(task: DownloadTask, kind: DownloadErrorKind, detail: String) {
        Log.w(LOG_TAG, failureLogLine(task.id, task.site, kind, detail, hidden = task.isHidden))
    }

    /** System stop (constraints lost, quota) or user pause/cancel. */
    private suspend fun onStopped(taskId: Long) {
        deps.engine.cancel(taskKey(taskId))
        val current = deps.taskDao.byId(taskId)
        when {
            current == null -> cleanupRemoved(taskId)
            current.state == TaskState.Running -> {
                deps.taskDao.update(current.copy(state = TaskState.Queued))
                // Its request may carry constraints from before a relaxed setting (Running tasks aren't
                // restarted for that): get it re-enqueued with the current ones.
                try {
                    deps.onSystemStop(taskId)
                } catch (e: Exception) {
                    Log.w(LOG_TAG, "task $taskId: reconcile after stop failed", e)
                }
            }
        }
    }

    private fun cleanupRemoved(taskId: Long): Result {
        DownloadPaths.stagingDir(deps.stagingRoot, taskId).deleteRecursively()
        return Result.success()
    }

    private suspend fun showProgress(task: DownloadTask, fraction: Float, line: String) {
        showForeground(task.id, notifications.progress(task.id, task.title, line, fraction))
    }

    private suspend fun showForeground(taskId: Long, notification: android.app.Notification) {
        val info = notifications.foregroundInfo(taskId, notification)
        try {
            deps.foreground?.invoke(info) ?: setForeground(info)
        } catch (e: IllegalStateException) { // includes ForegroundServiceStartNotAllowedException
            // Foreground start not allowed right now (e.g. app in background on API 31+); keep downloading.
        }
    }

    companion object {
        const val KEY_TASK_ID = "taskId"
        const val PROGRESS_INTERVAL_MS = 500L
        const val MAX_NETWORK_ATTEMPTS = 10
        internal const val SAVED = "Saved to Library"
        internal const val PAUSED = "Paused"
        internal const val WAITING = "Waiting"
        internal const val STARTING = "Starting…"

        const val LOG_TAG = "Unchuko/Download"

        fun failureLogLine(taskId: Long, site: String, kind: DownloadErrorKind, detail: String, hidden: Boolean = false) =
            if (hidden) "task $taskId kind=${kind.name} (hidden)" else "task $taskId site=$site kind=${kind.name}: $detail"

        // One per task id that ran in this process (a few bytes each); never removed, so no lock races.
        private val taskLocks = ConcurrentHashMap<Long, Mutex>()
        private fun taskLock(taskId: Long): Mutex = taskLocks.getOrPut(taskId) { Mutex() }

        fun uniqueName(taskId: Long) = "download-$taskId"
        fun taskKey(taskId: Long) = "download-$taskId"
    }
}
