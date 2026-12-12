package app.unchuko.download

import android.content.Context
import androidx.work.ListenableWorker
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import app.unchuko.data.dao.LibraryDao
import app.unchuko.data.dao.TaskDao
import app.unchuko.data.settings.DownloadSettings
import app.unchuko.data.vault.CookieVault
import app.unchuko.engine.MediaEngine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import java.io.File

/** Everything [DownloadWorker] needs; built by Koin in the app and by hand in tests. */
class DownloadDeps(
    val taskDao: TaskDao,
    val libraryDao: LibraryDao,
    val engine: MediaEngine,
    val engineInit: EngineInitializer,
    val vault: CookieVault,
    val publisher: Publisher,
    /** Per-task staging dirs live in `<stagingRoot>/<taskId>` so `--continue` resumes across runs. */
    val stagingRoot: File,
    /** Plain-text cookie files exist here only for the length of one yt-dlp run. */
    val cookiesTmpDir: File,
    /** Where `<base>.<lang>.vtt` sidecars go after a download (filesDir/subs); null skips them. */
    val subtitles: SubtitleStore? = null,
    /** Ruling R31: process-wide download slots (DownloadDeps is a Koin single). */
    val downloadSlots: Semaphore = Semaphore(MAX_CONCURRENT_DOWNLOADS),
    /** Test seam: replaces the worker's setForeground (null = the real one). */
    val foreground: (suspend (androidx.work.ForegroundInfo) -> Unit)? = null,
    /**
     * A system stop (constraint lost, quota) put this Running task back to Queued; WorkManager reruns the same
     * request. The app re-enqueues it if the settings changed meanwhile ([DownloadQueue.reconcile]).
     */
    val onSystemStop: suspend (taskId: Long) -> Unit = {},
    /** Current Wi-Fi only / While charging settings, for the start gate. */
    val settings: suspend () -> DownloadSettings = { DownloadSettings() },
    /** The device right now ([DeviceConditionsMonitor.current]), for the start gate; unknown never blocks. */
    val deviceNow: () -> DeviceConditions = { DeviceConditions.Satisfied },
    /** The start gate deferred a task for [UnmetRules]: arm [RulesWakeup] so a frozen/killed app retries. */
    val onDeferred: suspend (UnmetRules) -> Unit = {},
    /** [RulesWakeupWorker] once the rules are met again ([DownloadQueue.reconcileQueued]). */
    val reconcileQueued: suspend () -> Unit = {},
    /**
     * Does a finished webm/mp4/mkv/ogg have a video track? Decides Movies vs Music for a Best/Video download
     * ([LibraryMapping.kindOf]); null = can't tell (keep the selection's kind). Blocking: called on IO.
     */
    val hasVideoTrack: (File) -> Boolean? = { null },
)

const val MAX_CONCURRENT_DOWNLOADS = 2

object DownloadPaths {
    fun stagingRoot(context: Context) = File(context.filesDir, "staging")
    fun stagingDir(root: File, taskId: Long) = File(root, taskId.toString())
    fun cookiesTmp(context: Context) = File(context.noBackupFilesDir, "cookies-tmp")
    fun hiddenDir(context: Context) = File(context.filesDir, "hidden")
    fun subsDir(context: Context) = File(context.filesDir, "subs")
}

/** Plain-text cookie temp files must not outlive a yt-dlp run, even across process death. */
object CookieTmp {
    /** Deletes everything inside [dir] (keeps the dir). Call synchronously at app start, before WorkManager. */
    fun wipe(dir: File) {
        dir.listFiles()?.forEach { it.deleteRecursively() }
    }
}

/**
 * Initializes the engine in two parts, each exactly once, shared by app start-up, the share sheet, the updater
 * and the worker (whichever is first). A fetch needs only Python and yt-dlp ([ensureFetch]); a download also
 * needs FFmpeg ([ensureDownload]), so the first share after an install does not wait for the FFmpeg unpack.
 * A part that fails is retried by the next caller.
 */
class EngineInitializer(private val engine: MediaEngine) {
    private val fetchPart = Once { engine.init() }
    private val ffmpegPart = Once { engine.initFfmpeg() }

    /** Python and yt-dlp ready: enough for [MediaEngine.fetchInfo]. */
    suspend fun ensureFetch() = fetchPart.run()

    /** Everything a download needs: the fetch part, then FFmpeg. */
    suspend fun ensureDownload() {
        fetchPart.run()
        ffmpegPart.run()
    }

    /** Full init (app start-up, in the background). */
    suspend fun ensure() = ensureDownload()

    private class Once(private val block: suspend () -> Unit) {
        private val mutex = Mutex()
        @Volatile private var done = false

        suspend fun run() {
            if (done) return
            mutex.withLock {
                if (!done) {
                    block()
                    done = true
                }
            }
        }
    }
}

/** Creates [DownloadWorker] with injected deps; returns null for other workers (default factory). */
class DownloadWorkerFactory(private val deps: () -> DownloadDeps) : WorkerFactory() {
    override fun createWorker(
        appContext: Context,
        workerClassName: String,
        workerParameters: WorkerParameters,
    ): ListenableWorker? = when (workerClassName) {
        DownloadWorker::class.java.name -> DownloadWorker(appContext, workerParameters, deps())
        RulesWakeupWorker::class.java.name -> RulesWakeupWorker(appContext, workerParameters, deps())
        else -> null
    }
}
