package app.unchuko.update

import android.app.Activity
import android.app.Application
import android.content.SharedPreferences
import android.os.Bundle
import androidx.work.Constraints
import androidx.work.NetworkType
import java.util.concurrent.atomic.AtomicBoolean
import app.unchuko.engine.UpdateOutcome
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** What one automatic check did. Only [Ran] touches the network. */
sealed interface CheckRun {
    data class Ran(val outcome: UpdateOutcome) : CheckRun
    data object NotDue : CheckRun
    data object NoNetwork : CheckRun
    data object Busy : CheckRun
}

/** Pure scheduling rules for the automatic yt-dlp check. */
object YtDlpSchedule {
    const val CHECK_INTERVAL_MS = 24 * 60 * 60 * 1000L
    /** A failed check is retried after this, not after a full day. */
    const val FAILURE_RETRY_MS = 60 * 60 * 1000L
    /** The periodic worker runs every ~24 h; this gap stops it re-checking right after a cold-start check. */
    const val WORKER_MIN_GAP_MS = 12 * 60 * 60 * 1000L
    /**
     * Every cold start checks; this floor only stops a crash / restart loop from re-checking. Shorter than
     * [FAILURE_RETRY_MS], so a failed check does not hold back the next cold start either.
     */
    const val COLD_START_FLOOR_MS = 2 * 60 * 1000L

    /**
     * Due when this app version never completed a check (fresh install or app update: no throttle),
     * never checked, the clock went back, or the gap since the last check has passed (1 h after a failure).
     */
    fun isDue(
        now: Long,
        lastCheckMs: Long,
        lastFailed: Boolean,
        checkedAppVersion: Long,
        appVersion: Long,
        minGapMs: Long = CHECK_INTERVAL_MS,
    ): Boolean {
        if (checkedAppVersion != appVersion) return true
        if (lastCheckMs == 0L || now < lastCheckMs) return true
        val gap = if (lastFailed) minOf(FAILURE_RETRY_MS, minGapMs) else minGapMs
        return now - lastCheckMs >= gap
    }

    /** Same network rule as downloads: Wi-Fi only means unmetered. */
    fun networkType(wifiOnly: Boolean): NetworkType = if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED

    fun constraints(wifiOnly: Boolean): Constraints = Constraints.Builder()
        .setRequiredNetworkType(networkType(wifiOnly))
        .setRequiresBatteryNotLow(true)
        .build()
}

class YtDlpDailyCheck(
    private val prefs: SharedPreferences,
    private val update: suspend () -> UpdateOutcome,
    /** Outcome plus the time the check started (not finished), for YtDlpStatus's newest-wins rule. */
    private val record: (outcome: UpdateOutcome, startedAtMs: Long) -> Unit,
    private val now: () -> Long,
    private val networkAllowed: suspend () -> Boolean,
    /** A download worker is running: skip without recording the time, so a retry tries again. */
    private val downloadsRunning: suspend () -> Boolean = { false },
    /** App versionCode: the first check after an install or app update ignores the throttle. */
    private val appVersion: Long = 0L,
    /** An automatic check installed a new yt-dlp (manual checks in Settings don't call this). */
    private val onUpdated: (version: String) -> Unit = {},
) {
    companion object {
        const val CHECK_INTERVAL_MS = YtDlpSchedule.CHECK_INTERVAL_MS
        private const val PREF_KEY = "ytdlp_last_check_ms"
        private const val PREF_FAILED = "ytdlp_last_check_failed"
        private const val PREF_APP_VERSION = "ytdlp_checked_app_version"

        /** Process-wide: the launch check and a worker run can't both pass isDue before either writes. */
        private val checkMutex = Mutex()
    }

    suspend fun runIfDue(minGapMs: Long = CHECK_INTERVAL_MS): CheckRun = checkMutex.withLock { runLocked(minGapMs) }

    /** The process just started (Application.onCreate): check unless one completed within the safety floor. */
    suspend fun runOnColdStart(): CheckRun = runIfDue(YtDlpSchedule.COLD_START_FLOOR_MS)

    private suspend fun runLocked(minGapMs: Long): CheckRun {
        val currentTime = now()
        val due = YtDlpSchedule.isDue(
            now = currentTime,
            lastCheckMs = prefs.getLong(PREF_KEY, 0L),
            lastFailed = prefs.getBoolean(PREF_FAILED, false),
            checkedAppVersion = prefs.getLong(PREF_APP_VERSION, -1L),
            appVersion = appVersion,
            minGapMs = minGapMs,
        )
        if (!due) return CheckRun.NotDue
        if (!networkAllowed()) return CheckRun.NoNetwork
        if (downloadsRunning()) return CheckRun.Busy

        val outcome = try {
            update()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            UpdateOutcome.Failed(e.message ?: "Unknown error")
        }
        val failed = outcome is UpdateOutcome.Failed
        prefs.edit().apply {
            putLong(PREF_KEY, currentTime)
            putBoolean(PREF_FAILED, failed)
            // Set on failure too: after a failed first check the normal gaps apply (cold-start floor / worker 1 h).
            putLong(PREF_APP_VERSION, appVersion)
        }.commit()
        record(outcome, currentTime)
        if (outcome is UpdateOutcome.Updated) onUpdated(outcome.version)
        return CheckRun.Ran(outcome)
    }
}

/**
 * The yt-dlp check of a fresh app open: waits only for the Python / yt-dlp part of engine init, not the FFmpeg
 * unpack the process start runs beside it. Started once per process, by [FirstActivityTrigger]: a warm resume or
 * a later activity never re-checks, and a background-only process start never checks (the daily worker does).
 */
class YtDlpColdStartCheck(
    private val ensureFetch: suspend () -> Unit,
    private val check: suspend () -> CheckRun,
    /** The check was skipped (no network / downloads running) or failed: try again in that many minutes. */
    private val retry: suspend (delayMinutes: Long) -> Unit,
) {
    private val started = AtomicBoolean(false)

    /** Launches the work in [scope] (a background dispatcher); false when it already started in this process. */
    fun start(scope: CoroutineScope): Boolean {
        if (!started.compareAndSet(false, true)) return false
        scope.launch {
            // A failed prep does not skip the check (as in YtDlpCheckWorker): the next init retries it.
            quietly { ensureFetch() }
            quietly {
                YtDlpCheckScheduler.retryDelayAfterLaunch(check())?.let { retry(it) }
            }
        }
        return true
    }

    private inline fun quietly(block: () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }
    }
}

/**
 * Calls [onFirst] when the process creates its first activity (Main or Share: the app was opened). Registered in
 * Application.onCreate, so "first" means first in this process; resumes and later activities do nothing, and a
 * process started only for background work (WorkManager, media service, boot) never creates one. A first activity
 * restored from saved state (the system killed the app in the background, the user came back) is the app loading
 * from where it was, not a fresh open: no call, and none later in that process.
 */
class FirstActivityTrigger(private val onFirst: () -> Unit) : Application.ActivityLifecycleCallbacks {
    private val fired = AtomicBoolean(false)

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
        if (fired.compareAndSet(false, true) && savedInstanceState == null) onFirst()
    }
    override fun onActivityStarted(activity: Activity) {}
    override fun onActivityResumed(activity: Activity) {}
    override fun onActivityPaused(activity: Activity) {}
    override fun onActivityStopped(activity: Activity) {}
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
    override fun onActivityDestroyed(activity: Activity) {}
}
