package app.unchuko

import android.app.Application
import android.os.Looper
import androidx.work.Configuration
import app.unchuko.di.appModule
import app.unchuko.download.CookieTmp
import app.unchuko.download.DownloadNotifications
import app.unchuko.download.DownloadPaths
import app.unchuko.download.DownloadWorkerFactory
import app.unchuko.download.EngineInitializer
import app.unchuko.login.wipeWebViewCookies
import app.unchuko.update.YtDlpDailyCheck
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
        // A process killed mid-login can leave site cookies in WebView's unencrypted jar: drop them once the
        // main thread is idle (loading the WebView provider is slow). The player WebView uses no cookies.
        Looper.myQueue().addIdleHandler {
            runCatching { wipeWebViewCookies() }
            false
        }
        val engineInit = get<EngineInitializer>()
        val dailyCheck = get<YtDlpDailyCheck>()
        appScope.launch {
            // Failure here is retried by the worker (EngineInitializer.ensure) before its first download.
            runCatching { engineInit.ensure() }
            runCatching { dailyCheck.runIfDue() }
        }
    }

    // On-demand WorkManager init (default initializer removed in the manifest) so the worker gets Koin deps.
    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(DownloadWorkerFactory { GlobalContext.get().get() })
            .build()
}
