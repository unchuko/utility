package app.unchuko

import android.app.Application
import android.os.Looper
import androidx.work.Configuration
import androidx.lifecycle.ProcessLifecycleOwner
import app.unchuko.appearance.AppIcon
import app.unchuko.appearance.IconApplier
import app.unchuko.appearance.PackageManagerIconSwitcher
import app.unchuko.appearance.enabledLauncherIcon
import app.unchuko.appearance.taskShowsOtherApp
import app.unchuko.data.dao.TaskDao
import app.unchuko.data.entities.TaskState
import app.unchuko.player.PlaybackService
import app.unchuko.di.appModule
import app.unchuko.download.ConstraintWatcher
import app.unchuko.download.CookieTmp
import app.unchuko.download.DownloadConstraintsSync
import app.unchuko.download.DownloadNotifications
import app.unchuko.download.DownloadPaths
import app.unchuko.download.DownloadWorkerFactory
import app.unchuko.download.EngineInitializer
import app.unchuko.login.wipeLeftoverLoginCookies
import app.unchuko.update.AppForeground
import app.unchuko.update.FirstActivityTrigger
import app.unchuko.update.YtDlpCheckScheduler
import app.unchuko.update.YtDlpColdStartCheck
import app.unchuko.update.YtDlpDailyCheck
import app.unchuko.data.settings.SettingsStore
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.koin.android.ext.android.get
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.GlobalContext
import org.koin.core.context.startKoin

class UnchukoApp : Application(), Configuration.Provider {
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        // Synchronously, before anything can get WorkManager (initialised on demand, so not yet running):
        // cookie files left by a run killed mid-download must not survive.
        CookieTmp.wipe(DownloadPaths.cookiesTmp(this))
        startKoin {
            androidContext(this@UnchukoApp)
            modules(appModule)
        }
        DownloadNotifications(this).ensureChannel()
        // A process killed mid-login can leave site cookies in WebView's unencrypted jar (the real ones live in the
        // encrypted vault): drop them once the main thread is idle. Only after a sign-in WebView was created since
        // the last wipe (a marker file), so a normal start never loads the slow WebView provider.
        Looper.myQueue().addIdleHandler {
            runCatching { wipeLeftoverLoginCookies(this) }
            false
        }
        registerActivityLifecycleCallbacks(get<AppForeground>())
        // A picked icon is only saved; its launcher alias is switched at the next stop of the app (switching in
        // the foreground closes the app on some launchers), never at start: see IconApplier.
        IconApplier(
            PackageManagerIconSwitcher(this),
            enabledAlias = { enabledLauncherIcon(this) },
            savedIcon = { AppIcon.fromKey(get<SettingsStore>().theme.first().appIcon) },
            foregroundElsewhere = { taskShowsOtherApp(this) },
            busy = {
                PlaybackService.isPlaying ||
                    get<TaskDao>().observeAll().first().any { it.state == TaskState.Running || it.state == TaskState.Queued }
            },
        ).register(ProcessLifecycleOwner.get().lifecycle, appScope)
        // Everything below is resolved off the main thread (Koin resolution is thread-safe; none of these
        // constructors needs a Looper): the updater's OkHttpClient, SharedPreferences, DownloadQueue and the
        // device-conditions monitor stay off every process's cold start.
        // Failure here is retried by the worker (EngineInitializer.ensure) before its first download.
        appScope.launch { runCatching { get<EngineInitializer>().ensure() } }
        // A fresh app open (first Main / Share activity of this process, incl. the first launch / onboarding)
        // checks yt-dlp with no 24 h throttle, as soon as Python / yt-dlp are ready (not after the FFmpeg unpack).
        // A skip (no network / download running) or failure is retried by one-time work. Never on a warm resume,
        // never in a background-only process (WorkManager, media service): the daily worker covers those.
        val ytDlpColdStart = YtDlpColdStartCheck(
            ensureFetch = { get<EngineInitializer>().ensureFetch() },
            check = { get<YtDlpDailyCheck>().runOnColdStart() },
            retry = { delay ->
                get<YtDlpCheckScheduler>().retrySoon(get<SettingsStore>().downloads.first().wifiOnly, delay)
            },
        )
        registerActivityLifecycleCallbacks(FirstActivityTrigger { ytDlpColdStart.start(appScope) })
        // Wi-Fi only / while charging changed (Downloads chips or Settings): re-enqueue queued/running work.
        appScope.launch { get<DownloadConstraintsSync>().run() }
        // ...and enforce them on running downloads (unplugged / off Wi-Fi), which not every device does itself.
        appScope.launch { get<ConstraintWatcher>().run() }
        appScope.launch {
            val scheduler = get<YtDlpCheckScheduler>()
            // Periodic ~24 h check; re-enqueued (UPDATE) when the Wi-Fi-only rule changes.
            get<SettingsStore>().downloads.map { it.wifiOnly }.distinctUntilChanged().collect { wifiOnly ->
                runCatching { scheduler.schedulePeriodic(wifiOnly) }
            }
        }
    }

    // On-demand WorkManager init (default initializer removed in the manifest) so the worker gets Koin deps.
    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(DownloadWorkerFactory { GlobalContext.get().get() })
            .build()
}
