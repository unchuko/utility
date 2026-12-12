package app.unchuko.engine

import android.content.Context
import android.util.Log
import app.unchuko.engine.model.MediaInfo
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

interface MediaEngine {
    /** Python and yt-dlp: all [fetchInfo] needs. */
    suspend fun init()
    /** FFmpeg (a large unpack on first run): needed by [download] for merging, converting and trimming. */
    suspend fun initFfmpeg() {}
    suspend fun fetchInfo(url: String, cookiesPath: String?): MediaInfo
    suspend fun download(
        taskKey: String,
        request: DownloadRequest,
        onProgress: (Float, String) -> Unit
    ): Result<String>
    fun cancel(taskKey: String)
    fun ytDlpVersion(): String?
}

private const val TAG = "YtDlpEngine"

/** Where youtubedl-android keeps yt-dlp (it runs `<this>/yt-dlp`). */
internal fun ytDlpDir(context: Context) = File(context.noBackupFilesDir, "youtubedl-android/yt-dlp")

class EngineFailure(val kind: DownloadErrorKind, val raw: String) : Exception(raw)

class YtDlpEngine(
    private val context: Context,
    /** Picks, per height, a codec this phone decodes. */
    private val playability: VideoPlayability = VideoPlayability.ALL,
) : MediaEngine {

    override suspend fun init() = withContext(Dispatchers.IO) {
        YoutubeDL.getInstance().init(context)
        // Before any yt-dlp run in this process, so old trees can go. Falls back to the zipapp on any failure.
        val dir = ytDlpDir(context)
        val bytecode = YtDlpBytecode(dir, restoreBundled = {
            restoreBundledYtDlp(context) { YoutubeDL.getInstance().init_ytdlp(context, dir) }
        })
            .prepare(deleteOld = true)
        if (bytecode !is YtDlpBytecode.Outcome.Launcher) Log.w(TAG, "yt-dlp runs from the zipapp: $bytecode")
        // aria2c is no longer bundled; drop what older versions unpacked (about 9 MB).
        File(context.noBackupFilesDir, "youtubedl-android/packages/aria2c").deleteRecursively()
        Unit
    }

    override suspend fun initFfmpeg() = withContext(Dispatchers.IO) {
        FFmpeg.getInstance().init(context)
    }

    override suspend fun fetchInfo(url: String, cookiesPath: String?): MediaInfo = withContext(Dispatchers.IO) {
        val cacheDir = context.cacheDir.absolutePath
        fetchInfoWithRetry(url, cookiesPath, cacheDir) { fast ->
            val args = YtDlpArgs.fetchArgs(url, cookiesPath, cacheDir, fastYoutube = fast)
            val request = YoutubeDLRequest(url)
            request.addCommands(args)
            val response = YoutubeDL.getInstance().execute(request, null)
            MediaInfoParser.parse(response.out, playability)
        }
    }

    override suspend fun download(
        taskKey: String,
        request: DownloadRequest,
        onProgress: (Float, String) -> Unit
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            // Build arguments from YtDlpArgs
            val args = YtDlpArgs.build(request)

            // The URL is the last element
            val url = args.last()

            // Convert flat list to YoutubeDLRequest using addCommands
            val ytdlRequest = YoutubeDLRequest(url)
            ytdlRequest.addCommands(args.dropLast(1))
            ytdlRequest.addOption("--progress") // --print implies quiet, so add --progress

            var finalPath: String? = null

            // Interruptible: a cancelled caller (WorkManager stop/REPLACE) interrupts the blocked thread, and
            // youtubedl-android then destroys the yt-dlp process instead of downloading on in the background.
            val response = runInterruptible {
                YoutubeDL.getInstance().execute(
                    ytdlRequest,
                    taskKey
                ) { progress, etaInSeconds, line ->
                    // Normalize progress: library uses 0-100 and starts at -1
                    val normalizedProgress = (progress / 100f).coerceIn(0f, 1f)

                    // Format status line
                    val statusLine = formatProgressLine(progress, line, etaInSeconds)

                    onProgress(normalizedProgress, statusLine)
                }
            }

            // Parse the output to find the final file path from --print after_move:filepath
            val output = response.out
            val lines = output.lines()
            for (line in lines) {
                // The --print after_move:filepath line contains the final path
                if (line.isNotBlank() && File(line).exists()) {
                    finalPath = line
                }
            }

            if (finalPath != null) {
                Result.success(finalPath)
            } else {
                // Keep yt-dlp's own output so the failure can be diagnosed ("Technical details", logcat).
                val raw = listOf(
                    "Could not determine output file path",
                    "stdout: " + ErrorDetail.tail(response.out.orEmpty(), 8),
                    "stderr: " + ErrorDetail.tail(response.err.orEmpty(), 8),
                ).joinToString("\n")
                Result.failure(EngineFailure(DownloadErrorKind.Unknown, raw))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val stderr = e.message ?: ""
            Result.failure(EngineFailure(ErrorClassifier.classify(stderr), stderr))
        }
    }

    override fun cancel(taskKey: String) {
        YoutubeDL.getInstance().destroyProcessById(taskKey)
    }

    override fun ytDlpVersion(): String? {
        val prefs = context.getSharedPreferences("youtubedl-android", Context.MODE_PRIVATE)
        return prefs.getString("dlpVersion", null)
    }
}

/**
 * Executes fetchInfo with fast-then-full retry logic.
 * Tries fast fetch first (player_skip=js for YouTube), retries without skip if needed.
 *
 * @param url The URL to fetch
 * @param cookiesPath Optional cookies file path
 * @param cacheDir Cache directory
 * @param fetch Lambda that performs the actual fetch (receives fastYoutube flag)
 * @return MediaInfo on success
 * @throws EngineFailure on failure
 */
internal suspend fun fetchInfoWithRetry(
    url: String,
    cookiesPath: String?,
    cacheDir: String,
    fetch: suspend (fast: Boolean) -> MediaInfo
): MediaInfo {
    // Try fast fetch for YouTube (with player_skip=js)
    val fastResult = runCatching {
        fetch(true)
    }

    // Rethrow CancellationException immediately to stop retry
    fastResult.exceptionOrNull()?.let { ex ->
        if (ex is CancellationException) throw ex
        // DRM is final: a second (full) yt-dlp run can't change it, so don't spend one.
        if (ex !is EngineFailure) {
            val stderr = ex.message ?: ""
            if (ErrorClassifier.classify(stderr, fetch = true) == DownloadErrorKind.DrmProtected) {
                throw EngineFailure(DownloadErrorKind.DrmProtected, stderr)
            }
        }
    }

    // Retry without player_skip if fast fetch failed or returned empty formats
    if (YtDlpArgs.shouldRetryFull(fastResult)) {
        val full = try {
            fetch(false)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val stderr = e.message ?: ""
            throw EngineFailure(ErrorClassifier.classify(stderr, fetch = true), stderr)
        }
        // Still nothing to download (e.g. an Instagram photo post): say so instead of an empty sheet.
        if (!full.isPlaylist && full.videoFormats.isEmpty() && full.audioFormats.isEmpty()) {
            throw EngineFailure(DownloadErrorKind.NoMedia, "No video or audio formats")
        }
        return full
    }

    // Fast fetch succeeded with formats, return it
    return fastResult.getOrThrow()
}

/**
 * Formats progress line in Figma style: "42% · 3.1 MB/s · 1:12 left"
 * Omits unknown parts cleanly. Leaves out percent if progress is negative.
 */
fun formatProgressLine(progressPct: Float, line: String?, etaSec: Long?): String {
    val parts = mutableListOf<String>()

    // Add percent if progress >= 0
    if (progressPct >= 0) {
        parts.add("${progressPct.toInt()}%")
    }

    // Extract and format speed from line
    line?.let {
        // Parse speeds like "3.10MiB/s" or "512.0KiB/s" into "3.1 MB/s" or "512.0 KB/s"
        val speedMatch = Regex("([0-9.]+)(Ki|Mi|Gi)?B/s").find(it)
        speedMatch?.let { match ->
            val value = match.groupValues[1].toFloatOrNull() ?: return@let
            val unit = match.groupValues[2]

            val formatted = when (unit) {
                "Ki" -> String.format(Locale.ROOT, "%.1f KB/s", value)
                "Mi" -> String.format(Locale.ROOT, "%.1f MB/s", value)
                "Gi" -> String.format(Locale.ROOT, "%.1f GB/s", value)
                else -> String.format(Locale.ROOT, "%.1f B/s", value)
            }
            parts.add(formatted)
        }
    }

    // Format ETA
    etaSec?.let { eta ->
        if (eta > 0) {
            val minutes = eta / 60
            val seconds = eta % 60
            parts.add("$minutes:${seconds.toString().padStart(2, '0')} left")
        }
    }

    return parts.joinToString(" · ")
}
