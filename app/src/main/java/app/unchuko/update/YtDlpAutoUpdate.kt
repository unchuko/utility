package app.unchuko.update

import android.Manifest
import android.app.Activity
import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.BackoffPolicy
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.unchuko.download.EngineInitializer
import app.unchuko.engine.UpdateOutcome
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import org.koin.core.context.GlobalContext
import java.util.concurrent.TimeUnit

/** Counts started activities: the app is "in the foreground" while at least one is started. */
class AppForeground : Application.ActivityLifecycleCallbacks {
    @Volatile private var started = 0
    val isForeground: Boolean get() = started > 0

    override fun onActivityStarted(activity: Activity) { started++ }
    override fun onActivityStopped(activity: Activity) { started = (started - 1).coerceAtLeast(0) }
    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
    override fun onActivityResumed(activity: Activity) {}
    override fun onActivityPaused(activity: Activity) {}
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
    override fun onActivityDestroyed(activity: Activity) {}
}

/** One-line app-wide messages shown as a snackbar by the shell (e.g. "yt-dlp updated to 2026.11.23"). */
class AppMessages {
    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages: SharedFlow<String> = _messages.asSharedFlow()
    /** False when nobody shows it (no shell collecting), so the caller can fall back to a notification. */
    fun post(message: String): Boolean = _messages.subscriptionCount.value > 0 && _messages.tryEmit(message)
}

/** "yt-dlp updated to X": snackbar in the foreground, otherwise a quiet notification (if allowed). */
class YtDlpUpdateNotifier(
    private val context: Context,
    private val foreground: AppForeground,
    private val messages: AppMessages,
) {
    fun announce(version: String) {
        val text = updatedMessage(version)
        if (foreground.isForeground && messages.post(text)) return
        notify(text)
    }

    private fun notify(text: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) return
        val nm = NotificationManagerCompat.from(context)
        if (!nm.areNotificationsEnabled()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "App updates", NotificationManager.IMPORTANCE_LOW),
            )
        }
        val open = context.packageManager.getLaunchIntentForPackage(context.packageName)
            ?.let { PendingIntent.getActivity(context, 0, it, PendingIntent.FLAG_IMMUTABLE) }
        val n = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(app.unchuko.R.drawable.ic_launcher_glyph_white)
            .setContentTitle(text)
            .setSilent(true)
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()
        try {
            nm.notify(NOTIFICATION_ID, n)
        } catch (_: SecurityException) {
            // permission revoked between the check and the post
        }
    }

    companion object {
        const val CHANNEL_ID = "updates"
        private const val NOTIFICATION_ID = 0x7D1
        fun updatedMessage(version: String) = "yt-dlp updated to $version"
    }
}

/** Periodic (~24 h) and retry-soon one-time work for the automatic yt-dlp check. */
class YtDlpCheckScheduler(private val context: Context) {
    /** UPDATE keeps the period's timing but applies a changed Wi-Fi-only rule. */
    fun schedulePeriodic(wifiOnly: Boolean) {
        val request = PeriodicWorkRequestBuilder<YtDlpCheckWorker>(24, TimeUnit.HOURS)
            .setConstraints(YtDlpSchedule.constraints(wifiOnly))
            // The launch check covers now; the first periodic run must not race it.
            .setInitialDelay(PERIODIC_INITIAL_DELAY_HOURS, TimeUnit.HOURS)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.MINUTES)
            .addTag(TAG)
            .build()
        WorkManager.getInstance(context)
            .enqueueUniquePeriodicWork(PERIODIC_NAME, ExistingPeriodicWorkPolicy.UPDATE, request)
    }

    /** The launch check was skipped (no allowed network / downloads running): try again once conditions allow. */
    fun retrySoon(wifiOnly: Boolean, delayMinutes: Long) {
        val request = OneTimeWorkRequestBuilder<YtDlpCheckWorker>()
            .setConstraints(YtDlpSchedule.constraints(wifiOnly))
            .setInitialDelay(delayMinutes, TimeUnit.MINUTES)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
            .addTag(TAG)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(RETRY_NAME, ExistingWorkPolicy.REPLACE, request)
    }

    companion object {
        const val TAG = "ytdlp-check"
        const val PERIODIC_NAME = "ytdlp-check-periodic"
        const val RETRY_NAME = "ytdlp-check-retry"
        const val PERIODIC_INITIAL_DELAY_HOURS = 12L

        /** What to do after a launch check: null = nothing; otherwise retry after that many minutes. */
        fun retryDelayAfterLaunch(run: CheckRun): Long? = when (run) {
            CheckRun.NoNetwork -> 0L // the work's network constraint does the waiting
            CheckRun.Busy -> 15L // a download is running; look again later
            is CheckRun.Ran -> if (run.outcome is UpdateOutcome.Failed) YtDlpSchedule.FAILURE_RETRY_MS / 60_000L else null
            CheckRun.NotDue -> null
        }
    }
}

/** Created by WorkManager's default factory (DownloadWorkerFactory returns null for it); deps from Koin. */
class YtDlpCheckWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val koin = GlobalContext.get()
        runCatching { koin.get<EngineInitializer>().ensure() }
        return when (val run = koin.get<YtDlpDailyCheck>().runIfDue(YtDlpSchedule.WORKER_MIN_GAP_MS)) {
            CheckRun.Busy, CheckRun.NoNetwork -> if (runAttemptCount < MAX_RETRIES) Result.retry() else Result.success()
            is CheckRun.Ran ->
                if (run.outcome is UpdateOutcome.Failed && runAttemptCount < MAX_RETRIES) Result.retry() else Result.success()
            CheckRun.NotDue -> Result.success()
        }
    }

    private companion object {
        const val MAX_RETRIES = 3
    }
}
