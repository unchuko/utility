package app.unchuko.di

import androidx.room.Room
import app.unchuko.data.database.UnchukoDatabase
import app.unchuko.data.database.updateItemHidden
import app.unchuko.data.database.MIGRATION_1_2
import app.unchuko.data.database.MIGRATION_2_3
import app.unchuko.data.database.MIGRATION_3_4
import app.unchuko.data.database.MIGRATION_4_5
import app.unchuko.data.settings.SettingsStore
import app.unchuko.data.vault.AndroidKeystoreKeyProvider
import app.unchuko.data.vault.CookieVault
import app.unchuko.download.DownloadDeps
import app.unchuko.download.DownloadPaths
import app.unchuko.download.DownloadQueue
import app.unchuko.download.EngineInitializer
import app.unchuko.download.Enqueuer
import app.unchuko.download.HiddenStore
import app.unchuko.download.SubtitleStore
import app.unchuko.download.MediaStorePublisher
import app.unchuko.download.Publisher
import app.unchuko.engine.GitHubReleaseDownloader
import app.unchuko.engine.MediaEngine
import app.unchuko.engine.YtDlpEngine
import app.unchuko.engine.YtDlpUpdater
import app.unchuko.sheet.CookieSource
import app.unchuko.sheet.FormatSheetViewModel
import app.unchuko.sheet.PresetResolver
import android.os.StatFs
import app.unchuko.data.dao.LibraryDao
import app.unchuko.data.dao.TaskDao
import app.unchuko.data.entities.MediaKind
import app.unchuko.downloads.DownloadsViewModel
import app.unchuko.downloads.QueueDownloadActions
import app.unchuko.downloads.externalDeviceStorage
import app.unchuko.home.AndroidClipboardSource
import app.unchuko.home.ClipboardWatcher
import app.unchuko.home.HomeViewModel
import app.unchuko.library.AndroidLibraryFileOps
import app.unchuko.library.LibraryViewModel
import app.unchuko.player.MediaControllerConnector
import app.unchuko.player.PlayerController
import app.unchuko.player.AutoPip
import app.unchuko.lock.LockController
import app.unchuko.BuildConfig
import app.unchuko.appearance.AppearanceViewModel
import app.unchuko.settings.HiddenItemsViewModel
import app.unchuko.settings.ItemUnhider
import app.unchuko.settings.YtDlpStatus
import app.unchuko.update.UpdateChecker
import app.unchuko.update.updateCheckerClient
import app.unchuko.update.YtDlpDailyCheck
import app.unchuko.library.selection.playerPlayback
import android.content.Context
import android.net.ConnectivityManager
import androidx.core.content.getSystemService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import androidx.work.WorkInfo
import androidx.work.WorkManager
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module
import java.io.File

val appModule = module {
    // Engine
    single<MediaEngine> { YtDlpEngine(androidContext(), get<app.unchuko.player.DecoderSupport>().asPlayability()) }
    single { EngineInitializer(get()) }
    single { YtDlpUpdater(androidContext(), GitHubReleaseDownloader(GitHubReleaseDownloader.createDefaultClient())) }

    // Data
    single {
        Room.databaseBuilder(androidContext(), UnchukoDatabase::class.java, "unchuko.db")
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
            .build()
    }
    single { get<UnchukoDatabase>().libraryDao() }
    single { get<UnchukoDatabase>().taskDao() }
    single { get<UnchukoDatabase>().presetDao() }
    single { get<UnchukoDatabase>().siteDao() }
    single { CookieVault(File(androidContext().filesDir, "vault"), AndroidKeystoreKeyProvider()) }
    single { SettingsStore(androidContext()) }
    single { app.unchuko.onboarding.TipsController(get<SettingsStore>()) }
    // App lock state lives for the process (cold start = locked); shared by every activity.
    single { LockController(get(), CoroutineScope(SupervisorJob() + Dispatchers.Default)) }

    // Downloads
    single<Publisher> { MediaStorePublisher(androidContext()) }
    single { HiddenStore(androidContext(), get()) }
    single { SubtitleStore(DownloadPaths.subsDir(androidContext())) }
    single { DownloadQueue(androidContext(), get(), get<SettingsStore>().downloads, get()) }
    single<Enqueuer> { get<DownloadQueue>() }
    single {
        val queue = get<DownloadQueue>()
        val monitor = get<app.unchuko.download.DeviceConditionsMonitor>()
        app.unchuko.download.DownloadConstraintsSync(
            settings = get<SettingsStore>().downloads,
            conditions = { monitor.conditions.first() },
            reconcile = { queue.reconcileQueued() },
            reapply = { restartRunning -> queue.reapplyConstraints(restartRunning) },
        )
    }
    single { app.unchuko.download.DeviceConditionsMonitor(androidContext()) }
    single {
        val queue = get<DownloadQueue>()
        app.unchuko.download.ConstraintWatcher(
            settings = get<SettingsStore>().downloads,
            tasks = get<TaskDao>().observeActive(), // it only looks at queued and running tasks
            conditions = get<app.unchuko.download.DeviceConditionsMonitor>().conditions,
            pauseRunning = { ids -> queue.requeueRunningForConstraints(ids) },
            reconcile = { queue.reconcileQueued() },
        )
    }

    // Format sheet
    single { PresetResolver(get()) }
    single { app.unchuko.player.DecoderSupport(app.unchuko.player.DecoderSupport::androidCaps) }
    viewModel {
        val context = androidContext()
        val settings = get<SettingsStore>()
        val updater = get<YtDlpUpdater>()
        val decoders = get<app.unchuko.player.DecoderSupport>()
        FormatSheetViewModel(
            engine = get(),
            presets = get(),
            queue = get(),
            // Staging (where yt-dlp writes first) lives in filesDir; MediaStore is on the same volume.
            freeSpace = { StatFs(context.filesDir.path).availableBytes },
            cookies = CookieSource(get(), DownloadPaths.cookiesTmp(context)),
            defaultSubtitleLang = { settings.downloads.first().defaultSubtitleLang },
            updateEngine = { updater.updateIfNewer() },
            engineInit = get(),
            canPlay = { decoders.canPlay(it) },
            videoCap = decoders::videoCap,
            matcher = app.unchuko.sheet.LibraryMatcher(
                library = get(),
                activeTaskUrls = get<TaskDao>()::activeUrls,
                filesExist = app.unchuko.sheet.LibraryMatcher.androidFilesExist(context),
            ),
        )
    }
    single {
        DownloadDeps(
            taskDao = get(),
            libraryDao = get(),
            engine = get(),
            engineInit = get(),
            vault = get(),
            publisher = get(),
            stagingRoot = DownloadPaths.stagingRoot(androidContext()),
            cookiesTmpDir = DownloadPaths.cookiesTmp(androidContext()),
            subtitles = get(),
            onSystemStop = { taskId -> get<DownloadQueue>().reconcile(taskId) },
            settings = { get<SettingsStore>().downloads.first() },
            deviceNow = get<app.unchuko.download.DeviceConditionsMonitor>()::current,
            onDeferred = { unmet ->
                app.unchuko.download.RulesWakeup.arm(androidx.work.WorkManager.getInstance(androidContext()), unmet)
            },
            reconcileQueued = { get<DownloadQueue>().reconcileQueued() },
            hasVideoTrack = app.unchuko.download.MediaTracks::hasVideoTrack,
        )
    }

    // Players: Media3 controller for music / background audio (one connection per process)
    single { PlayerController(get(), MediaControllerConnector(androidContext())) }
    single { AutoPip() }

    // App shell screens
    single { ClipboardWatcher(AndroidClipboardSource(androidContext())) } // offered-set lives for the process
    viewModel { HomeViewModel(get(), get()) }
    viewModel {
        val tasks = get<TaskDao>()
        val db = get<UnchukoDatabase>()
        val settings = get<SettingsStore>()
        LibraryViewModel(
            get(),
            AndroidLibraryFileOps(androidContext(), get(), get()),
            saveHidden = { db.updateItemHidden(it) },
            onDeleted = { tasks.deleteDoneForItem(it) },
            playback = playerPlayback(get()),
            viewModes = settings.libraryViewModes,
            saveViewModes = settings::updateLibraryViewModes,
        )
    }
    viewModel {
        val library = get<LibraryDao>()
        val tasks = get<TaskDao>()
        val files = AndroidLibraryFileOps(androidContext(), get(), get())
        val player = get<PlayerController>()
        DownloadsViewModel(
            tasks = tasks.observeVisible(),
            settings = get<SettingsStore>().downloads,
            videoBytes = library.observeTotalSize(MediaKind.Video),
            musicBytes = library.observeTotalSize(MediaKind.Audio),
            deviceStorage = ::externalDeviceStorage,
            actions = QueueDownloadActions(get(), get(), get()),
            conditions = get<app.unchuko.download.DeviceConditionsMonitor>().conditions,
            onDeleteLibraryItem = { itemId ->
                app.unchuko.library.deleteLibraryItem(itemId, library, files) {
                    tasks.deleteDoneForItem(it)
                    player.removeFromQueue(setOf(it)) // a deleted file must not stay queued
                }
            },
        )
    }

    // Settings (Task 13)
    single {
        YtDlpStatus(androidContext().getSharedPreferences("unchuko_prefs", Context.MODE_PRIVATE))
    }
    single { app.unchuko.update.AppForeground() }
    single { app.unchuko.update.AppMessages() }
    single { app.unchuko.update.YtDlpUpdateNotifier(androidContext(), get(), get()) }
    single { app.unchuko.update.YtDlpCheckScheduler(androidContext()) }
    single { app.unchuko.library.LibraryImporter(androidContext(), get(), get()) }
    single { UpdateChecker(updateCheckerClient(), BuildConfig.VERSION_NAME) }
    single {
        val context = androidContext()
        val prefs = context.getSharedPreferences("unchuko_prefs", Context.MODE_PRIVATE)
        val updater = get<YtDlpUpdater>()
        val status = get<YtDlpStatus>()
        val settings = get<SettingsStore>()
        YtDlpDailyCheck(
            prefs = prefs,
            update = { updater.updateIfNewer() },
            record = { outcome, startedAt -> status.record(outcome, atMs = startedAt) },
            now = { System.currentTimeMillis() },
            networkAllowed = {
                val wifiOnly = settings.downloads.first().wifiOnly
                if (!wifiOnly) {
                    true
                } else {
                    val cm = context.getSystemService<ConnectivityManager>()
                    cm?.isActiveNetworkMetered == false
                }
            },
            downloadsRunning = {
                WorkManager.getInstance(context).getWorkInfosByTagFlow(DownloadQueue.TAG).first()
                    .any { it.state == WorkInfo.State.RUNNING }
            },
            appVersion = BuildConfig.VERSION_CODE.toLong(),
            onUpdated = get<app.unchuko.update.YtDlpUpdateNotifier>()::announce,
        )
    }
    viewModel {
        val store = get<SettingsStore>()
        val context = androidContext()
        AppearanceViewModel(store.theme, { store.updateTheme(it) }, { app.unchuko.appearance.enabledLauncherIcon(context) })
    }
    viewModel {
        val library = get<LibraryDao>()
        val db = get<UnchukoDatabase>()
        // Row + task flags in one transaction; a throw rolls both back and ItemUnhider removes the published copy.
        val unhider = ItemUnhider(get<HiddenStore>()) { db.updateItemHidden(it) }
        HiddenItemsViewModel(get<SettingsStore>().lock, library.observeHidden(), unhider::unhide)
    }
}
