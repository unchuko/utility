package app.unchuko.download

import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.ListenableWorker
import androidx.work.NetworkType
import androidx.work.WorkManager
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import androidx.work.workDataOf
import app.unchuko.data.dao.LibraryDao
import app.unchuko.data.dao.TaskDao
import app.unchuko.data.database.UnchukoDatabase
import app.unchuko.data.entities.DownloadTask
import app.unchuko.data.entities.MediaKind
import app.unchuko.data.entities.TaskState
import app.unchuko.data.settings.DownloadSettings
import app.unchuko.data.vault.CookieVault
import app.unchuko.engine.DownloadErrorKind
import app.unchuko.engine.DownloadRequest
import app.unchuko.engine.EngineFailure
import app.unchuko.engine.FakeMediaEngine
import app.unchuko.engine.MediaEngine
import app.unchuko.engine.Selection
import app.unchuko.engine.model.MediaInfo
import app.unchuko.engine.siteDisplayName
import app.unchuko.engine.siteKey
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class DownloadWorkerTest {
    private lateinit var context: Context
    private lateinit var database: UnchukoDatabase
    private lateinit var taskDao: TaskDao
    private lateinit var libraryDao: LibraryDao
    private lateinit var engine: FakeMediaEngine
    private lateinit var vault: CookieVault
    private lateinit var settingsFlow: MutableStateFlow<DownloadSettings>
    private lateinit var publisher: FakePublisher
    private lateinit var root: File
    private lateinit var stagingRoot: File
    private lateinit var cookiesTmpDir: File
    private lateinit var deps: DownloadDeps

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, UnchukoDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        taskDao = database.taskDao()
        libraryDao = database.libraryDao()
        engine = FakeMediaEngine()

        root = File(context.cacheDir, "dl-test").apply { deleteRecursively(); mkdirs() }
        stagingRoot = File(root, "staging").apply { mkdirs() }
        cookiesTmpDir = File(root, "cookies-tmp").apply { mkdirs() }
        vault = CookieVault(File(root, "vault"), TestKeyProvider())
        settingsFlow = MutableStateFlow(DownloadSettings())
        publisher = FakePublisher()

        deps = DownloadDeps(
            taskDao = taskDao,
            libraryDao = libraryDao,
            engine = engine,
            engineInit = EngineInitializer(engine),
            vault = vault,
            publisher = publisher,
            stagingRoot = stagingRoot,
            cookiesTmpDir = cookiesTmpDir,
        )
    }

    @After
    fun teardown() {
        database.close()
        root.deleteRecursively()
    }

    private fun createWorker(taskId: Long): DownloadWorker =
        TestListenableWorkerBuilder<DownloadWorker>(context)
            .setInputData(workDataOf(DownloadWorker.KEY_TASK_ID to taskId))
            .setWorkerFactory(DownloadWorkerFactory { deps })
            .build()

    private suspend fun insertTask(
        url: String,
        site: String,
        title: String = "Test Video",
        selection: Selection = Selection.Best,
    ): Long {
        val request = DownloadRequest(url = url, selection = selection, outputDir = "/ignored")
        return taskDao.insert(
            DownloadTask(
                url = url,
                title = title,
                site = site,
                thumbnailUrl = "https://i.ytimg.com/vi/abc/hqdefault.jpg",
                requestJson = Json.encodeToString(DownloadRequest.serializer(), request),
                state = TaskState.Queued,
                createdAt = System.currentTimeMillis(),
            )
        )
    }

    private fun stagedFile(taskId: Long, name: String): File {
        val dir = File(stagingRoot, taskId.toString()).apply { mkdirs() }
        return File(dir, name).apply { writeText("fake media bytes") }
    }

    @Test
    fun successInsertsLibraryItemAndMarksDone() = runTest {
        val taskId = insertTask("https://youtube.com/watch?v=abc", "youtube.com")
        val staged = stagedFile(taskId, "Test Video [abc].mp4")
        engine.enqueueDownloadResult(Result.success(staged.absolutePath))

        val result = createWorker(taskId).doWork()

        assertEquals(ListenableWorker.Result.success(), result)
        val task = assertNotNull(taskDao.byId(taskId))
        assertEquals(TaskState.Done, task.state)
        assertEquals(1f, task.progress)
        val item = assertNotNull(libraryDao.byId(assertNotNull(task.libraryItemId)))
        assertEquals("Test Video", item.title)
        assertEquals("abc", item.mediaId)
        assertEquals("youtube.com", item.site)
        assertEquals(MediaKind.Video, item.kind)
        assertEquals("Best · MP4", item.formatLabel)
        assertEquals(publisher.nextResult, item.contentUri)
        assertEquals(listOf(PublishCall(staged, MediaKind.Video, false)), publisher.publishCalls)
        // Engine wrote into the stable per-task staging dir.
        assertEquals(File(stagingRoot, taskId.toString()).absolutePath, engine.downloadCalls.single().request.outputDir)
    }

    /** JioSaavn album entry: Best falls back to the site's only (audio) format. Music, not Movies. */
    @Test
    fun bestThatProducedAnM4aIsPublishedAsAudio() = runTest {
        val taskId = insertTask("https://www.jiosaavn.com/song/leja-re/OQsEfQFVUXk", "jiosaavn.com")
        val staged = stagedFile(taskId, "Leja Re [IcoLuefJ].m4a")
        engine.enqueueDownloadResult(Result.success(staged.absolutePath))

        assertEquals(ListenableWorker.Result.success(), createWorker(taskId).doWork())

        val task = assertNotNull(taskDao.byId(taskId))
        assertEquals(TaskState.Done, task.state)
        val item = assertNotNull(libraryDao.byId(assertNotNull(task.libraryItemId)))
        assertEquals(MediaKind.Audio, item.kind)
        assertEquals("M4A", item.formatLabel)
        assertEquals(listOf(PublishCall(staged, MediaKind.Audio, false)), publisher.publishCalls)
    }

    @Test
    fun bestThatProducedAnAudioOnlyWebmIsAudioAndProbedOnce() = runTest {
        val probed = mutableListOf<File>()
        deps = DownloadDeps(
            taskDao, libraryDao, engine, EngineInitializer(engine), vault, publisher, stagingRoot, cookiesTmpDir,
            hasVideoTrack = { probed += it; false },
        )
        val taskId = insertTask("https://soundcloud.com/a/b", "soundcloud.com")
        val staged = stagedFile(taskId, "B [123].webm")
        engine.enqueueDownloadResult(Result.success(staged.absolutePath))

        assertEquals(ListenableWorker.Result.success(), createWorker(taskId).doWork())

        val item = assertNotNull(libraryDao.byId(assertNotNull(assertNotNull(taskDao.byId(taskId)).libraryItemId)))
        assertEquals(MediaKind.Audio, item.kind)
        assertEquals(listOf(staged), probed)
        assertEquals(MediaKind.Audio, publisher.publishCalls.single().kind)
    }

    @Test
    fun subtitleSidecarMovedAndServed() = runTest {
        val subsDir = File(root, "subs")
        val subtitles = SubtitleStore(subsDir)
        val subDeps = DownloadDeps(
            taskDao, libraryDao, engine, EngineInitializer(engine), vault, publisher,
            stagingRoot, cookiesTmpDir, subtitles,
        )
        val taskId = insertTask("https://youtube.com/watch?v=abc", "youtube.com")
        val staged = stagedFile(taskId, "Test Video [abc].mp4")
        File(staged.parentFile, "Test Video [abc].en.vtt").writeText("WEBVTT\n\n00:00.000 --> 00:01.000\nHello\n")
        engine.enqueueDownloadResult(Result.success(staged.absolutePath))

        TestListenableWorkerBuilder<DownloadWorker>(context)
            .setInputData(workDataOf(DownloadWorker.KEY_TASK_ID to taskId))
            .setWorkerFactory(DownloadWorkerFactory { subDeps })
            .build()
            .doWork()

        val itemId = assertNotNull(taskDao.byId(taskId)?.libraryItemId)
        assertTrue(File(subsDir, "$itemId.en.vtt").isFile)
        assertEquals(listOf("en"), subtitles.languages(itemId))

        assertTrue(subtitles.file(itemId, "en")!!.readText().contains("Hello"))

        subtitles.delete(itemId)
        assertTrue(subtitles.languages(itemId).isEmpty())
    }

    @Test
    fun needsLoginMarksFailedWithKind() = runTest {
        val taskId = insertTask("https://instagram.com/p/abc", "instagram.com", title = "Test Post")
        engine.enqueueDownloadResult(
            Result.failure(EngineFailure(DownloadErrorKind.NeedsLogin, "Sign in to confirm"))
        )

        val result = createWorker(taskId).doWork()

        assertEquals(ListenableWorker.Result.failure(), result)
        val task = assertNotNull(taskDao.byId(taskId))
        assertEquals(TaskState.Failed, task.state)
        assertEquals("NeedsLogin", task.errorKind)
        assertEquals("Instagram needs sign-in — tap to fix", task.statusLine)
        assertTrue(publisher.publishCalls.isEmpty())
    }

    /** A playlist entry that turns out DRM-protected: final failure, no retry, nothing in the Library. */
    @Test
    fun drmEntryFailsForGoodWithoutRetryOrLibraryItem() = runTest {
        val taskId = insertTask("https://example.com/embed/1", "example.com", title = "Song")
        engine.enqueueDownloadResult(
            Result.failure(EngineFailure(DownloadErrorKind.DrmProtected, "ERROR: [generic] 1: This video is DRM protected"))
        )

        val result = createWorker(taskId).doWork()

        assertEquals(ListenableWorker.Result.failure(), result)
        val task = assertNotNull(taskDao.byId(taskId))
        assertEquals(TaskState.Failed, task.state)
        assertEquals("DrmProtected", task.errorKind)
        assertEquals("DRM-protected — can't be downloaded", task.statusLine)
        assertNull(task.libraryItemId)
        assertTrue(publisher.publishCalls.isEmpty())
        assertFalse(ErrorCopy.canRetry(DownloadErrorKind.valueOf(assertNotNull(task.errorKind))))
    }

    @Test
    fun networkErrorRetries() = runTest {
        val taskId = insertTask("https://youtube.com/watch?v=xyz", "youtube.com")
        engine.enqueueDownloadResult(
            Result.failure(EngineFailure(DownloadErrorKind.Network, "Network is unreachable"))
        )

        val result = createWorker(taskId).doWork()

        assertEquals(ListenableWorker.Result.retry(), result)
        val task = assertNotNull(taskDao.byId(taskId))
        assertEquals(TaskState.Queued, task.state)
        assertNull(task.errorKind)
        assertEquals("Connection lost — will retry", task.statusLine)
    }

    @Test
    fun finalNetworkFailureSaysTapForDetails() = runTest {
        val taskId = insertTask("https://youtube.com/watch?v=xyz", "youtube.com")
        engine.enqueueDownloadResult(Result.failure(EngineFailure(DownloadErrorKind.Network, "Timed out")))
        val worker = TestListenableWorkerBuilder<DownloadWorker>(context)
            .setInputData(workDataOf(DownloadWorker.KEY_TASK_ID to taskId))
            .setWorkerFactory(DownloadWorkerFactory { deps })
            .setRunAttemptCount(DownloadWorker.MAX_NETWORK_ATTEMPTS - 1)
            .build()

        assertEquals(ListenableWorker.Result.failure(), worker.doWork())
        val task = assertNotNull(taskDao.byId(taskId))
        assertEquals(TaskState.Failed, task.state)
        assertEquals("Connection lost — tap for details", task.statusLine)
    }

    @Test
    fun pausedBeforeStartIsNotOverwritten() = runTest {
        val taskId = insertTask("https://youtube.com/watch?v=abc", "youtube.com")
        val queuedSnapshot = assertNotNull(taskDao.byId(taskId))
        // The user pauses after the worker read the row but before it marks it Running.
        taskDao.update(queuedSnapshot.copy(state = TaskState.Paused, statusLine = "Paused"))
        var first = true
        val racingDao = object : app.unchuko.data.dao.TaskDao by taskDao {
            override suspend fun byId(id: Long): DownloadTask? =
                if (first) { first = false; queuedSnapshot } else taskDao.byId(id)
        }
        val racingDeps = DownloadDeps(
            racingDao, libraryDao, engine, EngineInitializer(engine), vault, publisher, stagingRoot, cookiesTmpDir,
        )
        val worker = TestListenableWorkerBuilder<DownloadWorker>(context)
            .setInputData(workDataOf(DownloadWorker.KEY_TASK_ID to taskId))
            .setWorkerFactory(DownloadWorkerFactory { racingDeps })
            .build()

        worker.doWork()

        assertEquals(TaskState.Paused, assertNotNull(taskDao.byId(taskId)).state)
        assertTrue(engine.downloadCalls.isEmpty())
    }

    @Test
    fun onlyTwoDownloadsRunConcurrently() = runTest {
        val active = java.util.concurrent.atomic.AtomicInteger(0)
        val maxActive = java.util.concurrent.atomic.AtomicInteger(0)
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        val slowEngine = object : MediaEngine by engine {
            override suspend fun download(
                taskKey: String,
                request: DownloadRequest,
                onProgress: (Float, String) -> Unit,
            ): Result<String> {
                val now = active.incrementAndGet()
                maxActive.updateAndGet { maxOf(it, now) }
                try {
                    gate.await()
                } finally {
                    active.decrementAndGet()
                }
                return Result.failure(EngineFailure(DownloadErrorKind.Unknown, "done"))
            }
        }
        val sharedDeps = DownloadDeps(
            taskDao, libraryDao, slowEngine, EngineInitializer(slowEngine), vault, publisher, stagingRoot, cookiesTmpDir,
        )
        val ids = (1..3).map { insertTask("https://youtube.com/watch?v=$it", "youtube.com", title = "T$it") }
        val jobs = ids.map { id ->
            val worker = TestListenableWorkerBuilder<DownloadWorker>(context)
                .setInputData(workDataOf(DownloadWorker.KEY_TASK_ID to id))
                .setWorkerFactory(DownloadWorkerFactory { sharedDeps })
                .build()
            backgroundScope.launch(kotlinx.coroutines.Dispatchers.Default) { worker.doWork() }
        }
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            kotlinx.coroutines.withTimeout(10_000) {
                while (active.get() < 2 || taskDao.observeAll().first().none { it.statusLine == "Waiting" }) {
                    kotlinx.coroutines.delay(20)
                }
                kotlinx.coroutines.delay(200) // give a third download the chance to (wrongly) start
            }
        }
        assertEquals(2, active.get())
        val waiting = taskDao.observeAll().first().single { it.statusLine == "Waiting" }
        assertEquals(TaskState.Queued, waiting.state)

        gate.complete(Unit)
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            kotlinx.coroutines.withTimeout(10_000) { jobs.forEach { it.join() } }
        }
        assertEquals(2, maxActive.get())
        assertTrue(taskDao.observeAll().first().all { it.state == TaskState.Failed })
    }

    @Test
    fun waitingWorkerRunsInForeground() = runTest {
        val events = java.util.Collections.synchronizedList(mutableListOf<String>())
        val real = kotlinx.coroutines.sync.Semaphore(2)
        val slots = object : kotlinx.coroutines.sync.Semaphore by real {
            override suspend fun acquire() {
                events += "acquire"
                real.acquire()
            }
        }
        val recordingDeps = DownloadDeps(
            taskDao, libraryDao, engine, EngineInitializer(engine), vault, publisher, stagingRoot, cookiesTmpDir,
            downloadSlots = slots,
            foreground = { info ->
                events += "fg:" + info.notification.extras.getCharSequence(android.app.Notification.EXTRA_TEXT)
            },
        )
        repeat(2) { real.acquire() } // both slots busy
        val taskId = insertTask("https://youtube.com/watch?v=w", "youtube.com")
        engine.enqueueDownloadResult(Result.failure(EngineFailure(DownloadErrorKind.Unknown, "done")))
        val worker = TestListenableWorkerBuilder<DownloadWorker>(context)
            .setInputData(workDataOf(DownloadWorker.KEY_TASK_ID to taskId))
            .setWorkerFactory(DownloadWorkerFactory { recordingDeps })
            .build()
        val job = backgroundScope.launch(kotlinx.coroutines.Dispatchers.Default) { worker.doWork() }
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            kotlinx.coroutines.withTimeout(10_000) { while ("acquire" !in events) kotlinx.coroutines.delay(10) }
        }
        assertEquals(listOf("fg:Waiting for a free slot", "acquire"), events.toList())

        real.release()
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            kotlinx.coroutines.withTimeout(10_000) { job.join() }
        }
        assertEquals("fg:Starting…", events[2])
    }

    @Test
    fun rerunReusesSameRequestAndContinues() = runTest {
        val taskId = insertTask("https://youtube.com/watch?v=big", "youtube.com", title = "Big Video")
        engine.enqueueDownloadResult(Result.failure(EngineFailure(DownloadErrorKind.Network, "Timed out")))
        assertEquals(ListenableWorker.Result.retry(), createWorker(taskId).doWork())

        val staged = stagedFile(taskId, "Big Video [big].mp4")
        engine.enqueueDownloadResult(Result.success(staged.absolutePath))
        assertEquals(ListenableWorker.Result.success(), createWorker(taskId).doWork())

        val calls = engine.downloadCalls
        assertEquals(2, calls.size)
        assertEquals(calls[0].ytDlpArgs, calls[1].ytDlpArgs)
        assertTrue("--continue" in calls[0].ytDlpArgs)
        assertTrue("--continue" in calls[1].ytDlpArgs)
    }

    @Test
    fun cookiesFileDeletedAfterRun() = runTest {
        vault.put("youtube.com", ".youtube.com\tTRUE\t/\tTRUE\t0\tCONSENT\tYES+1")
        val taskId = insertTask("https://youtube.com/watch?v=abc", "youtube.com")
        val staged = stagedFile(taskId, "Test Video [abc].mp4")
        engine.enqueueDownloadResult(Result.success(staged.absolutePath))

        createWorker(taskId).doWork()

        val path = assertNotNull(engine.downloadCalls.single().cookiesPath)
        assertTrue(path.startsWith(cookiesTmpDir.absolutePath))
        assertFalse(File(path).exists())
    }

    @Test
    fun userPauseDuringDownloadIsNotFailure() = runTest {
        val taskId = insertTask("https://youtube.com/watch?v=abc", "youtube.com")
        // Engine whose process gets killed by a user pause: queue flips the row to Paused first,
        // then the engine returns the failure from the destroyed yt-dlp process.
        val pausingEngine = object : MediaEngine by engine {
            override suspend fun download(
                taskKey: String,
                request: DownloadRequest,
                onProgress: (Float, String) -> Unit,
            ): Result<String> {
                val result = engine.download(taskKey, request, onProgress)
                taskDao.update(taskDao.byId(taskId)!!.copy(state = TaskState.Paused, statusLine = "Paused"))
                return result
            }
        }
        engine.enqueueDownloadResult(Result.failure(EngineFailure(DownloadErrorKind.Unknown, "process destroyed")))
        val pausingDeps = DownloadDeps(
            taskDao, libraryDao, pausingEngine, EngineInitializer(pausingEngine), vault, publisher,
            stagingRoot, cookiesTmpDir,
        )
        val worker = TestListenableWorkerBuilder<DownloadWorker>(context)
            .setInputData(workDataOf(DownloadWorker.KEY_TASK_ID to taskId))
            .setWorkerFactory(DownloadWorkerFactory { pausingDeps })
            .build()

        worker.doWork()

        val task = assertNotNull(taskDao.byId(taskId))
        assertEquals(TaskState.Paused, task.state)
        assertNull(task.errorKind)
        assertEquals("Paused", task.statusLine)
    }

    /** Same shape MediaInfoParser produces: `site` is the display name ("YouTube"), not the key. */
    private fun parserShapedInfo(url: String) = MediaInfo(
        url = url, id = "x", title = "Test Video", uploader = null,
        site = siteDisplayName(siteKey(url)), durationSec = 10, thumbnailUrl = null,
        videoFormats = emptyList(), audioFormats = emptyList(), subtitleLangs = emptyList(),
    )

    /** Test WorkManager; the real worker never runs through it, we only inspect scheduled requests. */
    private fun initTestWorkManager() = WorkManagerTestInitHelper.initializeTestWorkManager(
        context,
        Configuration.Builder()
            .setExecutor(SynchronousExecutor())
            .setWorkerFactory(DownloadWorkerFactory { error("not run via WorkManager in these tests") })
            .build(),
    )

    @Test
    fun enqueueStoresSiteKeyAndCookiesApply() = runTest {
        initTestWorkManager()
        vault.put("youtube.com", ".youtube.com\tTRUE\t/\tTRUE\t0\tSID\tsecret")
        val queue = DownloadQueue(context, taskDao, settingsFlow, engine) { WorkManager.getInstance(context) }
        val info = parserShapedInfo("https://www.youtube.com/watch?v=x")
        assertEquals("YouTube", info.site)

        val taskId = queue.enqueue(info, DownloadRequest(url = info.url, selection = Selection.Best, outputDir = "/x"))
        assertEquals("youtube.com", taskDao.byId(taskId)?.site)

        val staged = stagedFile(taskId, "Test Video [x].mp4")
        engine.enqueueDownloadResult(Result.success(staged.absolutePath))
        assertEquals(ListenableWorker.Result.success(), createWorker(taskId).doWork())

        assertNotNull(engine.downloadCalls.single().cookiesPath)
        val task = assertNotNull(taskDao.byId(taskId))
        assertEquals("youtube.com", task.site)
        assertEquals("youtube.com", libraryDao.byId(assertNotNull(task.libraryItemId))?.site)
    }

    @Test
    fun enqueueCarriesUploaderAndCompletionWritesIt() = runTest {
        initTestWorkManager()
        val queue = DownloadQueue(context, taskDao, settingsFlow, engine) { WorkManager.getInstance(context) }
        val info = parserShapedInfo("https://music.youtube.com/watch?v=x").copy(uploader = "Track Artist")

        val taskId = queue.enqueue(info, DownloadRequest(url = info.url, selection = Selection.AudioMp3(320), outputDir = "/x"))
        assertEquals("Track Artist", taskDao.byId(taskId)?.uploader)

        val staged = stagedFile(taskId, "Test Video [x].mp3")
        engine.enqueueDownloadResult(Result.success(staged.absolutePath))
        assertEquals(ListenableWorker.Result.success(), createWorker(taskId).doWork())

        val task = assertNotNull(taskDao.byId(taskId))
        assertEquals("Track Artist", task.uploader)
        assertEquals("Track Artist", libraryDao.byId(assertNotNull(task.libraryItemId))?.uploader)
    }

    @Test
    fun blankUploaderIsStoredAsNull() = runTest {
        initTestWorkManager()
        val queue = DownloadQueue(context, taskDao, settingsFlow, engine) { WorkManager.getInstance(context) }
        val info = parserShapedInfo("https://www.youtube.com/watch?v=x").copy(uploader = "  ")
        val taskId = queue.enqueue(info, DownloadRequest(url = info.url, selection = Selection.Best, outputDir = "/x"))
        assertNull(taskDao.byId(taskId)?.uploader)
    }

    @Test
    fun taskQueuedWithoutUploaderStillCompletes() = runTest {
        // Rows queued before DB v4 have no uploader.
        val taskId = insertTask("https://youtube.com/watch?v=abc", "youtube.com")
        assertNull(taskDao.byId(taskId)?.uploader)
        val staged = stagedFile(taskId, "Test Video [abc].mp4")
        engine.enqueueDownloadResult(Result.success(staged.absolutePath))

        assertEquals(ListenableWorker.Result.success(), createWorker(taskId).doWork())

        val task = assertNotNull(taskDao.byId(taskId))
        assertEquals(TaskState.Done, task.state)
        assertNull(libraryDao.byId(assertNotNull(task.libraryItemId))?.uploader)
    }

    @Test
    fun unknownFailureStoresRedactedDetailAndLogsIt() = runTest {
        val taskId = insertTask("https://youtube.com/watch?v=abc", "youtube.com")
        val stderr = (1..30).joinToString("\n") { "[debug] line $it" } +
            "\nCookie: SID=topsecret\nERROR: unable to download https://r1.googlevideo.com/videoplayback?sig=SIGVALUE&expire=1"
        engine.enqueueDownloadResult(Result.failure(EngineFailure(DownloadErrorKind.Unknown, stderr)))

        assertEquals(ListenableWorker.Result.failure(), createWorker(taskId).doWork())

        val task = assertNotNull(taskDao.byId(taskId))
        assertEquals("Unknown", task.errorKind)
        val detail = assertNotNull(task.errorDetail)
        assertEquals(20, detail.lines().size)
        assertTrue(detail.endsWith("ERROR: unable to download https://r1.googlevideo.com/videoplayback?<redacted>"))
        assertFalse(detail.contains("topsecret"))
        assertFalse(detail.contains("SIGVALUE"))
        val logged = org.robolectric.shadows.ShadowLog.getLogsForTag(DownloadWorker.LOG_TAG).last()
        assertEquals(android.util.Log.WARN, logged.type)
        assertEquals("task $taskId site=youtube.com kind=Unknown: $detail", logged.msg)
    }

    @Test
    fun hiddenTaskLogsNoTitleAndStoresNoDetail() = runTest {
        val taskId = insertTask("https://youtube.com/watch?v=abc", "youtube.com", title = "Vault Secret Title")
        taskDao.update(assertNotNull(taskDao.byId(taskId)).copy(isHidden = true))
        val stderr = "[download] Destination: /data/user/0/app.unchuko/files/staging/$taskId/Vault Secret Title [abc].mp4\n" +
            "ERROR: Postprocessing: Conversion failed for Vault Secret Title"
        engine.enqueueDownloadResult(Result.failure(EngineFailure(DownloadErrorKind.Unknown, stderr)))

        createWorker(taskId).doWork()

        val logged = org.robolectric.shadows.ShadowLog.getLogsForTag(DownloadWorker.LOG_TAG).last().msg
        assertEquals("task $taskId kind=Unknown (hidden)", logged)
        assertFalse(logged.contains("Vault Secret Title"))
        assertFalse(logged.contains("youtube"))
        assertNull(taskDao.byId(taskId)?.errorDetail)
    }

    @Test
    fun visibleTaskDetailHasNoFileName() = runTest {
        val taskId = insertTask("https://youtube.com/watch?v=abc", "youtube.com", title = "Some Title")
        val stderr = "[Merger] Merging formats into \"/data/user/0/app.unchuko/files/staging/$taskId/Some Title [abc].mp4\"\n" +
            "ERROR: Postprocessing: Conversion failed!"
        engine.enqueueDownloadResult(Result.failure(EngineFailure(DownloadErrorKind.Unknown, stderr)))

        createWorker(taskId).doWork()

        val detail = assertNotNull(taskDao.byId(taskId)?.errorDetail)
        assertFalse(detail.contains("Some Title"))
        assertTrue(detail.contains("<file>.mp4"))
        assertTrue(detail.endsWith("ERROR: Postprocessing: Conversion failed!"))
        assertFalse(org.robolectric.shadows.ShadowLog.getLogsForTag(DownloadWorker.LOG_TAG).last().msg.contains("Some Title"))
    }

    @Test
    fun hugeFailureDetailIsCapped() = runTest {
        val taskId = insertTask("https://youtube.com/watch?v=abc", "youtube.com")
        val stderr = (1..20).joinToString("\n") { "WARNING " + "w ".repeat(400) } + "\nERROR: last"
        engine.enqueueDownloadResult(Result.failure(EngineFailure(DownloadErrorKind.Unknown, stderr)))

        createWorker(taskId).doWork()

        val detail = assertNotNull(taskDao.byId(taskId)?.errorDetail)
        assertTrue(detail.length <= app.unchuko.engine.ErrorDetail.MAX_CHARS)
        assertTrue(detail.endsWith("ERROR: last"))
    }

    @Test
    fun nonEngineExceptionDetailHasTypeAndMessage() = runTest {
        val taskId = insertTask("https://youtube.com/watch?v=abc", "youtube.com")
        engine.enqueueDownloadResult(Result.failure(IllegalStateException("muxer died")))

        createWorker(taskId).doWork()

        assertEquals("IllegalStateException: muxer died", taskDao.byId(taskId)?.errorDetail)
    }

    @Test
    fun networkRetryLogsButClearsDetail() = runTest {
        val taskId = insertTask("https://youtube.com/watch?v=xyz", "youtube.com")
        taskDao.update(assertNotNull(taskDao.byId(taskId)).copy(errorDetail = "old"))
        engine.enqueueDownloadResult(Result.failure(EngineFailure(DownloadErrorKind.Network, "Network is unreachable")))

        assertEquals(ListenableWorker.Result.retry(), createWorker(taskId).doWork())

        assertNull(taskDao.byId(taskId)?.errorDetail)
        assertEquals(
            "task $taskId site=youtube.com kind=Network: Network is unreachable",
            org.robolectric.shadows.ShadowLog.getLogsForTag(DownloadWorker.LOG_TAG).last().msg,
        )
    }

    @Test
    fun successClearsDetail() = runTest {
        val taskId = insertTask("https://youtube.com/watch?v=abc", "youtube.com")
        taskDao.update(assertNotNull(taskDao.byId(taskId)).copy(errorDetail = "old failure"))
        engine.enqueueDownloadResult(Result.success(stagedFile(taskId, "Test Video [abc].mp4").absolutePath))

        assertEquals(ListenableWorker.Result.success(), createWorker(taskId).doWork())

        val task = assertNotNull(taskDao.byId(taskId))
        assertEquals(TaskState.Done, task.state)
        assertNull(task.errorDetail)
    }

    @Test
    fun queueRetryClearsKindAndDetail() = runTest {
        initTestWorkManager()
        val queue = DownloadQueue(context, taskDao, settingsFlow, engine) { WorkManager.getInstance(context) }
        val taskId = insertTask("https://youtube.com/watch?v=abc", "youtube.com")
        taskDao.update(
            assertNotNull(taskDao.byId(taskId)).copy(state = TaskState.Failed, errorKind = "Unknown", errorDetail = "boom")
        )

        queue.retry(taskId)

        val task = assertNotNull(taskDao.byId(taskId))
        assertEquals(TaskState.Queued, task.state)
        assertNull(task.errorKind)
        assertNull(task.errorDetail)
    }

    @Test
    fun queueRetryRefusesFinalKinds() = runTest {
        initTestWorkManager()
        val queue = DownloadQueue(context, taskDao, settingsFlow, engine) { WorkManager.getInstance(context) }
        for (kind in listOf("DrmProtected", "Unavailable")) {
            val taskId = insertTask("https://example.com/$kind", "example.com")
            taskDao.update(assertNotNull(taskDao.byId(taskId)).copy(state = TaskState.Failed, errorKind = kind, errorDetail = "x"))

            queue.retry(taskId)

            val task = assertNotNull(taskDao.byId(taskId))
            assertEquals(TaskState.Failed, task.state, kind)
            assertEquals(kind, task.errorKind)
        }
    }

    @Test
    fun downloadsNeedsLoginRetriesAfterSignIn() = runTest {
        initTestWorkManager()
        val queue = DownloadQueue(context, taskDao, settingsFlow, engine) { WorkManager.getInstance(context) }
        val taskId = insertTask("https://www.facebook.com/x/videos/1", "facebook.com")
        taskDao.update(
            assertNotNull(taskDao.byId(taskId)).copy(state = TaskState.Failed, errorKind = DownloadErrorKind.NeedsLogin.name)
        )
        // Downloads row → Login(site, retryTaskId) → "Done" saved the cookies.
        val retried = mutableListOf<Long>()
        val followUp = app.unchuko.login.SignInFollowUp(
            app.unchuko.nav.Login("facebook.com", retryTaskId = taskId),
            openSheet = { error("no sheet from a Downloads sign-in") },
            retryDownload = { retried += it },
        )

        followUp.onSignedIn()
        retried.forEach { queue.retry(it) }

        assertEquals(listOf(taskId), retried)
        val task = assertNotNull(taskDao.byId(taskId))
        assertEquals(TaskState.Queued, task.state)
        assertNull(task.errorKind)
        assertEquals(1, WorkManager.getInstance(context).getWorkInfosForUniqueWork(DownloadWorker.uniqueName(taskId)).get().size)
    }

    @Test
    fun noDuplicateEnqueueWhenSignInCompletesTwice() = runTest {
        initTestWorkManager()
        val queue = DownloadQueue(context, taskDao, settingsFlow, engine) { WorkManager.getInstance(context) }
        val taskId = insertTask("https://www.facebook.com/x/videos/1", "facebook.com")
        taskDao.update(
            assertNotNull(taskDao.byId(taskId)).copy(state = TaskState.Failed, errorKind = DownloadErrorKind.NeedsLogin.name)
        )
        val retried = mutableListOf<Long>()
        val followUp = app.unchuko.login.SignInFollowUp(
            app.unchuko.nav.Login("facebook.com", retryTaskId = taskId),
            openSheet = {},
            retryDownload = { retried += it },
        )

        followUp.onSignedIn()
        followUp.onSignedIn() // a second "Done" (or callback) is ignored
        retried.forEach { queue.retry(it) }
        queue.retry(taskId) // and a stray extra retry only requeues a Failed task: no-op now

        assertEquals(listOf(taskId), retried)
        assertEquals(TaskState.Queued, assertNotNull(taskDao.byId(taskId)).state)
        assertEquals(1, WorkManager.getInstance(context).getWorkInfosForUniqueWork(DownloadWorker.uniqueName(taskId)).get().size)
        assertEquals(1, taskDao.observeAll().first().size)
    }

    @Test
    fun markRunningClearsDetail() = runTest {
        val taskId = insertTask("https://youtube.com/watch?v=abc", "youtube.com")
        taskDao.update(assertNotNull(taskDao.byId(taskId)).copy(errorDetail = "stale"))

        assertEquals(1, taskDao.markRunningIfQueued(taskId))

        assertNull(taskDao.byId(taskId)?.errorDetail)
    }

    @Test
    fun staleCookieTempFilesWipedOnStart() {
        val tmp = File(root, "cookies-tmp-start").apply { mkdirs() }
        File(tmp, "cookies-123.txt").writeText("# Netscape HTTP Cookie File\nsecret")
        File(tmp, "nested").mkdirs()
        File(tmp, "nested/cookies-9.txt").writeText("secret")

        CookieTmp.wipe(tmp)

        assertTrue(tmp.listFiles().isNullOrEmpty())
        CookieTmp.wipe(File(root, "does-not-exist")) // no-op, must not throw
    }

    @Test
    fun wifiOnlySetsUnmeteredConstraint() = runTest {
        initTestWorkManager()
        settingsFlow.value = DownloadSettings(wifiOnly = true, whileChargingOnly = false)
        val queue = DownloadQueue(context, taskDao, settingsFlow, engine) { WorkManager.getInstance(context) }
        val info = parserShapedInfo("https://youtube.com/watch?v=abc")

        val taskId = queue.enqueue(info, DownloadRequest(url = info.url, selection = Selection.Best, outputDir = "/x"))

        val infos = WorkManager.getInstance(context).getWorkInfosForUniqueWork("download-$taskId").get()
        val constraints = infos.single().constraints
        assertEquals(NetworkType.UNMETERED, constraints.requiredNetworkType)
        assertFalse(constraints.requiresCharging())
        assertEquals(TaskState.Queued, taskDao.byId(taskId)?.state)
    }

    @Test
    fun resumeAllRequeuesOnlyPausedTasksOldestFirstWithConstraints() = runTest {
        initTestWorkManager()
        settingsFlow.value = DownloadSettings(wifiOnly = true, whileChargingOnly = true)
        suspend fun add(state: TaskState, createdAt: Long) = taskDao.insert(
            DownloadTask(
                url = "https://youtube.com/watch?v=$createdAt", title = "T$createdAt", site = "youtube.com",
                thumbnailUrl = null, requestJson = "{}", state = state, statusLine = "s", createdAt = createdAt,
            )
        )
        val newerPaused = add(TaskState.Paused, 300)
        val failed = add(TaskState.Failed, 100)
        val olderPaused = add(TaskState.Paused, 200)
        val running = add(TaskState.Running, 150)
        val done = add(TaskState.Done, 50)
        val requeued = mutableListOf<Long>()
        val recordingDao = object : TaskDao by taskDao {
            override suspend fun update(task: DownloadTask) {
                if (task.state == TaskState.Queued) requeued += task.id
                taskDao.update(task)
            }
        }
        val queue = DownloadQueue(context, recordingDao, settingsFlow, engine) { WorkManager.getInstance(context) }

        queue.resumeAll()

        assertEquals(listOf(olderPaused, newerPaused), requeued)
        assertEquals(TaskState.Queued, taskDao.byId(olderPaused)?.state)
        assertEquals("", taskDao.byId(newerPaused)?.statusLine)
        assertEquals(TaskState.Failed, taskDao.byId(failed)?.state)
        assertEquals(TaskState.Running, taskDao.byId(running)?.state)
        assertEquals(TaskState.Done, taskDao.byId(done)?.state)
        val wm = WorkManager.getInstance(context)
        val constraints = wm.getWorkInfosForUniqueWork("download-$olderPaused").get().single().constraints
        assertEquals(NetworkType.UNMETERED, constraints.requiredNetworkType)
        assertFalse(constraints.requiresCharging()) // While charging is enforced by the app, not WorkManager
        assertTrue(wm.getWorkInfosForUniqueWork("download-$newerPaused").get().isNotEmpty())
        assertTrue(wm.getWorkInfosForUniqueWork("download-$failed").get().isEmpty())
    }

    @Test
    fun resumeAllResumesExactlyWhatPauseAllPaused() = runTest {
        initTestWorkManager()
        suspend fun add(state: TaskState, createdAt: Long, hidden: Boolean = false) = taskDao.insert(
            DownloadTask(
                url = "https://youtube.com/watch?v=$createdAt", title = "T$createdAt", site = "youtube.com",
                thumbnailUrl = null, requestJson = "{}", state = state, createdAt = createdAt, isHidden = hidden,
            )
        )
        val queued = add(TaskState.Queued, 1)
        val running = add(TaskState.Running, 2)
        val hiddenQueued = add(TaskState.Queued, 3, hidden = true)
        val failed = add(TaskState.Failed, 4)
        val done = add(TaskState.Done, 5, hidden = true)
        val queue = DownloadQueue(context, taskDao, settingsFlow, engine) { WorkManager.getInstance(context) }
        suspend fun ids(state: TaskState) =
            taskDao.observeAll().first().filter { it.state == state }.map { it.id }.toSet()

        queue.pauseAll()
        val paused = ids(TaskState.Paused)
        assertEquals(setOf(queued, running, hiddenQueued), paused)

        queue.resumeAll()
        assertEquals(paused, ids(TaskState.Queued))
        assertEquals(emptySet(), ids(TaskState.Paused))
        assertEquals(TaskState.Failed, taskDao.byId(failed)?.state)
        assertEquals(TaskState.Done, taskDao.byId(done)?.state)
    }

    /** The one unfinished request for [taskId] (REPLACE cancels the old one). */
    private fun activeWork(taskId: Long) = WorkManager.getInstance(context)
        .getWorkInfosForUniqueWork(DownloadWorker.uniqueName(taskId)).get()
        .filter { !it.state.isFinished }
        .single()

    private suspend fun addTask(state: TaskState, statusLine: String = "", createdAt: Long = 1) = taskDao.insert(
        DownloadTask(
            url = "https://youtube.com/watch?v=$createdAt", title = "T$createdAt", site = "youtube.com",
            thumbnailUrl = null, requestJson = "{}", state = state, statusLine = statusLine, createdAt = createdAt,
        )
    )

    @Test
    fun reapplyWifiOnlyReplacesQueuedWorkButChargingIsNeverAWorkConstraint() = runTest {
        initTestWorkManager()
        settingsFlow.value = DownloadSettings(wifiOnly = false, whileChargingOnly = false)
        val queue = DownloadQueue(context, taskDao, settingsFlow, engine) { WorkManager.getInstance(context) }
        val info = parserShapedInfo("https://youtube.com/watch?v=abc")
        val taskId = queue.enqueue(info, DownloadRequest(url = info.url, selection = Selection.Best, outputDir = "/x"))
        val before = activeWork(taskId)

        settingsFlow.value = DownloadSettings(wifiOnly = false, whileChargingOnly = true)
        queue.reapplyConstraints(restartRunning = false)
        assertEquals(before.id, activeWork(taskId).id) // the start gate and the watcher enforce it
        assertFalse(activeWork(taskId).constraints.requiresCharging())

        settingsFlow.value = DownloadSettings(wifiOnly = true, whileChargingOnly = true)
        queue.reapplyConstraints(restartRunning = false)
        val after = activeWork(taskId)
        assertTrue(after.id != before.id)
        assertFalse(after.constraints.requiresCharging())
        assertEquals(NetworkType.UNMETERED, after.constraints.requiredNetworkType)
        assertEquals(TaskState.Queued, taskDao.byId(taskId)?.state)
        assertTrue(engine.cancelledTaskKeys.isEmpty()) // no live process to kill for a Queued row
    }

    @Test
    fun reapplyRequeuesRunningTaskWithNewConstraintsAndKeepsPartialFiles() = runTest {
        initTestWorkManager()
        settingsFlow.value = DownloadSettings(wifiOnly = true, whileChargingOnly = true)
        val taskId = addTask(TaskState.Running, statusLine = "45% · 2 MiB/s")
        val partial = stagedFile(taskId, "Test Video [abc].mp4.part")
        val queue = DownloadQueue(context, taskDao, settingsFlow, engine, stagingRoot) {
            WorkManager.getInstance(context)
        }

        queue.reapplyConstraints(restartRunning = true)

        val task = assertNotNull(taskDao.byId(taskId))
        assertEquals(TaskState.Queued, task.state)
        assertEquals("", task.statusLine)
        assertTrue(partial.exists())
        assertTrue(engine.cancelledTaskKeys.isEmpty()) // the cancelled worker kills its own process
        val constraints = activeWork(taskId).constraints
        assertFalse(constraints.requiresCharging())
        assertEquals(NetworkType.UNMETERED, constraints.requiredNetworkType)
        // The replacement may start: the conditional Queued → Running still matches.
        assertEquals(1, taskDao.markRunningIfQueued(taskId))
    }

    @Test
    fun reapplyLeavesPausedFailedDoneAlone() = runTest {
        initTestWorkManager()
        settingsFlow.value = DownloadSettings(wifiOnly = true, whileChargingOnly = true)
        val paused = addTask(TaskState.Paused, "Paused", createdAt = 1)
        val failed = addTask(TaskState.Failed, "Failed", createdAt = 2)
        val done = addTask(TaskState.Done, "Saved to Library", createdAt = 3)
        val before = listOf(paused, failed, done).map { taskDao.byId(it) }
        val queue = DownloadQueue(context, taskDao, settingsFlow, engine) { WorkManager.getInstance(context) }

        queue.reapplyConstraints(restartRunning = true)

        assertEquals(before, listOf(paused, failed, done).map { taskDao.byId(it) })
        assertTrue(engine.cancelledTaskKeys.isEmpty())
        val wm = WorkManager.getInstance(context)
        listOf(paused, failed, done).forEach {
            assertTrue(wm.getWorkInfosForUniqueWork(DownloadWorker.uniqueName(it)).get().isEmpty())
        }
    }

    @Test
    fun reapplyAfterTogglingBackRemovesWifiConstraint() = runTest {
        initTestWorkManager()
        settingsFlow.value = DownloadSettings(wifiOnly = true, whileChargingOnly = true)
        val queue = DownloadQueue(context, taskDao, settingsFlow, engine) { WorkManager.getInstance(context) }
        val info = parserShapedInfo("https://youtube.com/watch?v=abc")
        val taskId = queue.enqueue(info, DownloadRequest(url = info.url, selection = Selection.Best, outputDir = "/x"))
        assertEquals(NetworkType.UNMETERED, activeWork(taskId).constraints.requiredNetworkType)

        settingsFlow.value = DownloadSettings(wifiOnly = false, whileChargingOnly = true)
        queue.reapplyConstraints(restartRunning = false)

        assertEquals(NetworkType.CONNECTED, activeWork(taskId).constraints.requiredNetworkType)
        assertEquals(TaskState.Queued, taskDao.byId(taskId)?.state)
    }

    @Test
    fun replacedRunningWorkerLeavesTaskQueuedNotFailed() = runTest {
        val taskId = insertTask("https://youtube.com/watch?v=abc", "youtube.com")
        // reapplyConstraints mid-download: row → Queued, then the yt-dlp process is killed.
        val requeuingEngine = object : MediaEngine by engine {
            override suspend fun download(
                taskKey: String,
                request: DownloadRequest,
                onProgress: (Float, String) -> Unit,
            ): Result<String> {
                assertEquals(1, taskDao.requeueIfRunning(taskId))
                return Result.failure(EngineFailure(DownloadErrorKind.Unknown, "process destroyed"))
            }
        }
        val requeuingDeps = DownloadDeps(
            taskDao, libraryDao, requeuingEngine, EngineInitializer(requeuingEngine), vault, publisher,
            stagingRoot, cookiesTmpDir,
        )
        val partial = stagedFile(taskId, "Test Video [abc].mp4.part")
        val worker = TestListenableWorkerBuilder<DownloadWorker>(context)
            .setInputData(workDataOf(DownloadWorker.KEY_TASK_ID to taskId))
            .setWorkerFactory(DownloadWorkerFactory { requeuingDeps })
            .build()

        assertEquals(ListenableWorker.Result.success(), worker.doWork())

        val task = assertNotNull(taskDao.byId(taskId))
        assertEquals(TaskState.Queued, task.state)
        assertNull(task.errorKind)
        assertTrue(partial.exists())
    }

    /**
     * Mimics a blocked yt-dlp `execute`: the first call ignores coroutine cancellation and returns only once
     * [cancel] destroys the "process"; later calls succeed with [nextPath]. Records the call order.
     */
    private class BlockingEngine(private val delegate: FakeMediaEngine) : MediaEngine by delegate {
        val events: MutableList<String> = java.util.Collections.synchronizedList(mutableListOf())
        val started = kotlinx.coroutines.channels.Channel<Unit>(kotlinx.coroutines.channels.Channel.UNLIMITED)
        private val killed = kotlinx.coroutines.CompletableDeferred<Unit>()
        @Volatile var nextPath: String? = null
        private var calls = 0

        override suspend fun download(
            taskKey: String,
            request: DownloadRequest,
            onProgress: (Float, String) -> Unit,
        ): Result<String> {
            events += "download"
            started.trySend(Unit)
            if (calls++ == 0) {
                onProgress(0.4f, "40%")
                kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) { killed.await() }
                return Result.failure(EngineFailure(DownloadErrorKind.Unknown, "process destroyed"))
            }
            return Result.success(assertNotNull(nextPath))
        }

        override fun cancel(taskKey: String) {
            events += "cancel"
            killed.complete(Unit)
        }
    }

    private fun workerWith(taskId: Long, workerDeps: DownloadDeps): DownloadWorker =
        TestListenableWorkerBuilder<DownloadWorker>(context)
            .setInputData(workDataOf(DownloadWorker.KEY_TASK_ID to taskId))
            .setWorkerFactory(DownloadWorkerFactory { workerDeps })
            .build()

    private fun depsWith(
        engine: MediaEngine,
        publisher: Publisher = this.publisher,
        onSystemStop: suspend (Long) -> Unit = {},
        device: () -> DeviceConditions = { DeviceConditions.Satisfied },
    ) = DownloadDeps(
        taskDao, libraryDao, engine, EngineInitializer(engine), vault, publisher, stagingRoot, cookiesTmpDir,
        foreground = {}, onSystemStop = onSystemStop, settings = { settingsFlow.value }, deviceNow = device,
    )

    @Test
    fun cancelledWorkerKillsBlockedEngineCallAndStaysQueued() = runTest {
        val taskId = insertTask("https://youtube.com/watch?v=abc", "youtube.com")
        val partial = stagedFile(taskId, "Test Video [abc].mp4.part")
        val blocking = BlockingEngine(engine)
        val stopped = mutableListOf<Long>()
        val job = launch { workerWith(taskId, depsWith(blocking, onSystemStop = { stopped += it })).doWork() }
        blocking.started.receive()

        job.cancel() // system stop: constraint lost
        job.join()

        assertEquals(listOf("download", "cancel"), blocking.events.take(2))
        val task = assertNotNull(taskDao.byId(taskId))
        assertEquals(TaskState.Queued, task.state) // onStopped: Running → Queued, not Failed
        assertNull(task.errorKind)
        assertTrue(partial.exists())
        assertEquals(listOf(taskId), stopped) // reconciled with the current settings
    }

    @Test
    fun replacedAfterRequeueDoesNotReportSystemStop() = runTest {
        val taskId = insertTask("https://youtube.com/watch?v=abc", "youtube.com")
        val blocking = BlockingEngine(engine)
        val stopped = mutableListOf<Long>()
        val job = launch { workerWith(taskId, depsWith(blocking, onSystemStop = { stopped += it })).doWork() }
        blocking.started.receive()

        assertEquals(1, taskDao.requeueIfRunning(taskId)) // reapplyConstraints, then REPLACE cancels us
        job.cancel()
        job.join()

        assertEquals("cancel", blocking.events[1])
        assertEquals(TaskState.Queued, taskDao.byId(taskId)?.state)
        assertTrue(stopped.isEmpty()) // reapply already enqueued the replacement
    }

    private val pluggedIn = DeviceConditions(unmetered = true, pluggedIn = true)
    private val unplugged = DeviceConditions(unmetered = true, pluggedIn = false)

    @Test
    fun unplugForceRequeuesRunningTaskKillsEngineAndReplacementWaitsAtTheGate() = runTest {
        initTestWorkManager()
        settingsFlow.value = DownloadSettings(wifiOnly = false, whileChargingOnly = true)
        val queue = DownloadQueue(context, taskDao, settingsFlow, engine, stagingRoot) {
            WorkManager.getInstance(context)
        }
        val info = parserShapedInfo("https://youtube.com/watch?v=abc")
        val taskId = queue.enqueue(info, DownloadRequest(url = info.url, selection = Selection.Best, outputDir = "/x"))
        val before = activeWork(taskId)
        assertFalse(before.constraints.requiresCharging())
        val partial = stagedFile(taskId, "Test Video [abc].mp4.part")
        var device = pluggedIn
        val blocking = BlockingEngine(engine)
        val stopped = mutableListOf<Long>()
        val workerDeps = depsWith(blocking, onSystemStop = { stopped += it }, device = { device })
        val worker = launch { workerWith(taskId, workerDeps).doWork() } // started while plugged in
        blocking.started.receive()
        assertEquals(TaskState.Running, taskDao.byId(taskId)?.state)

        device = unplugged
        // The settings-change path leaves it alone: nothing about its work changed.
        queue.reapplyConstraints(restartRunning = true)
        assertEquals(before.id, activeWork(taskId).id)

        assertEquals(listOf(taskId), queue.requeueRunningForConstraints(listOf(taskId))) // the watcher, 3 s on

        assertEquals(TaskState.Queued, taskDao.byId(taskId)?.state)
        val after = activeWork(taskId)
        assertTrue(after.id != before.id) // REPLACE cancels the running worker
        worker.cancel() // what that REPLACE does to the live worker
        worker.join()
        assertEquals(listOf("download", "cancel"), blocking.events.take(2)) // yt-dlp killed
        assertNull(taskDao.byId(taskId)?.errorKind)
        assertTrue(partial.exists()) // --continue on replug
        assertTrue(stopped.isEmpty())

        // The replacement runs at once (no charging constraint) and stops at the start gate: no loop.
        assertEquals(ListenableWorker.Result.success(), workerWith(taskId, workerDeps).doWork())
        assertEquals(1, blocking.events.count { it == "download" }) // no second yt-dlp call
        val task = assertNotNull(taskDao.byId(taskId))
        assertEquals(TaskState.Queued, task.state)
        assertEquals("Waiting for charging", task.statusLine)
    }

    @Test
    fun startGateDefersWithoutCallingTheEngine() = runTest {
        settingsFlow.value = DownloadSettings(wifiOnly = true, whileChargingOnly = true)
        val taskId = insertTask("https://youtube.com/watch?v=abc", "youtube.com")
        val worker = workerWith(taskId, depsWith(engine, device = { unplugged }))

        assertEquals(ListenableWorker.Result.success(), worker.doWork()) // not retry: the watcher re-enqueues

        assertTrue(engine.downloadCalls.isEmpty())
        val task = assertNotNull(taskDao.byId(taskId))
        assertEquals(TaskState.Queued, task.state)
        assertEquals("Waiting for charging", task.statusLine)
        assertNull(task.errorKind)

        // Off Wi-Fi too; a stale Running row (process died) is deferred the same way.
        taskDao.markRunningIfQueued(taskId)
        val offWifi = DeviceConditions(unmetered = false, pluggedIn = false)
        assertEquals(ListenableWorker.Result.success(), workerWith(taskId, depsWith(engine, device = { offWifi })).doWork())
        assertEquals("Waiting for Wi-Fi and charging", taskDao.byId(taskId)?.statusLine)
        assertEquals(TaskState.Queued, taskDao.byId(taskId)?.state)
        assertTrue(engine.downloadCalls.isEmpty())
    }

    @Test
    fun startGateLetsUnknownSettingOffAndPluggedInThrough() = runTest {
        val unknown = DeviceConditions(unmetered = null, pluggedIn = null)
        val cases = listOf(
            DownloadSettings(wifiOnly = true, whileChargingOnly = true) to unknown,
            DownloadSettings(wifiOnly = false, whileChargingOnly = false) to DeviceConditions(false, false),
            // Plugged in at 80 % battery protection ("not charging") still counts as plugged in.
            DownloadSettings(wifiOnly = true, whileChargingOnly = true) to pluggedIn,
        )
        cases.forEachIndexed { i, (settings, device) ->
            settingsFlow.value = settings
            val taskId = insertTask("https://youtube.com/watch?v=$i", "youtube.com")
            engine.enqueueDownloadResult(Result.success(stagedFile(taskId, "Test Video [$i].mp4").absolutePath))
            assertEquals(ListenableWorker.Result.success(), workerWith(taskId, depsWith(engine, device = { device })).doWork())
            assertEquals(TaskState.Done, taskDao.byId(taskId)?.state)
        }
        assertEquals(cases.size, engine.downloadCalls.size)
    }

    @Test
    fun replugReEnqueuesRowsTheGateDeferred() = runTest {
        initTestWorkManager()
        settingsFlow.value = DownloadSettings(wifiOnly = false, whileChargingOnly = true)
        val queue = DownloadQueue(context, taskDao, settingsFlow, engine) { WorkManager.getInstance(context) }
        val info = parserShapedInfo("https://youtube.com/watch?v=abc")
        val taskId = queue.enqueue(info, DownloadRequest(url = info.url, selection = Selection.Best, outputDir = "/x"))
        val deferredWork = activeWork(taskId).id
        // The gate deferred it: its work ended, the row is Queued "Waiting for charging".
        assertEquals(1, taskDao.deferIfActive(taskId, "Waiting for charging"))
        WorkManager.getInstance(context).cancelUniqueWork(DownloadWorker.uniqueName(taskId)).result.get()
        assertTrue(
            WorkManager.getInstance(context).getWorkInfosForUniqueWork(DownloadWorker.uniqueName(taskId)).get()
                .all { it.state.isFinished }
        )

        queue.reconcileQueued() // the watcher, 3 s after replug

        val fresh = activeWork(taskId)
        assertTrue(fresh.id != deferredWork)
        assertEquals(androidx.work.WorkInfo.State.ENQUEUED, fresh.state)
        assertFalse(fresh.constraints.requiresCharging())
        assertEquals(1, taskDao.markRunningIfQueued(taskId)) // the new run may start
    }

    @Test
    fun downloadFinishingDuringAnUnplugPauseStaysDone() = runTest {
        initTestWorkManager()
        settingsFlow.value = DownloadSettings(wifiOnly = false, whileChargingOnly = true)
        val queue = DownloadQueue(context, taskDao, settingsFlow, engine, stagingRoot) {
            WorkManager.getInstance(context)
        }
        val taskId = insertTask("https://youtube.com/watch?v=abc", "youtube.com")
        engine.enqueueDownloadResult(Result.success(stagedFile(taskId, "Test Video [abc].mp4").absolutePath))
        var job: kotlinx.coroutines.Job? = null
        // The unplug requeue lands while the finished file is being published.
        val publisher = object : Publisher {
            override suspend fun publish(file: File, kind: MediaKind, hidden: Boolean): String {
                assertEquals(listOf(taskId), queue.requeueRunningForConstraints(listOf(taskId)))
                assertNotNull(job).cancel()
                kotlinx.coroutines.yield()
                return "content://media/external/video/1"
            }
        }
        job = launch { workerWith(taskId, depsWith(engine, publisher)).doWork() }
        job.join()

        val task = assertNotNull(taskDao.byId(taskId))
        assertEquals(TaskState.Done, task.state)
        assertNotNull(libraryDao.byId(assertNotNull(task.libraryItemId)))
        // The replacement (unplugged) sees Done and exits without the gate rewriting the row.
        assertEquals(
            ListenableWorker.Result.success(),
            workerWith(taskId, depsWith(engine, publisher, device = { unplugged })).doWork(),
        )
        assertEquals(TaskState.Done, taskDao.byId(taskId)?.state)
        assertEquals(1, engine.downloadCalls.size)
    }

    private fun rulesWork(name: String) = WorkManager.getInstance(context).getWorkInfosForUniqueWork(name).get()

    @Test
    fun deferralArmsOneWakeupWithTheUnmetRuleAsHintAndABackstop() = runTest {
        initTestWorkManager()
        settingsFlow.value = DownloadSettings(wifiOnly = false, whileChargingOnly = true)
        val wm = WorkManager.getInstance(context)
        val workerDeps = DownloadDeps(
            taskDao, libraryDao, engine, EngineInitializer(engine), vault, publisher, stagingRoot, cookiesTmpDir,
            foreground = {}, settings = { settingsFlow.value }, deviceNow = { unplugged },
            onDeferred = { RulesWakeup.arm(wm, it) },
        )
        val first = insertTask("https://youtube.com/watch?v=a", "youtube.com")
        val second = insertTask("https://youtube.com/watch?v=b", "youtube.com")

        workerWith(first, workerDeps).doWork()
        workerWith(second, workerDeps).doWork() // KEEP: no second wake-up or backstop
        workerWith(first, workerDeps).doWork()

        val wakeup = rulesWork(RulesWakeup.WAKEUP).single()
        assertEquals(androidx.work.WorkInfo.State.ENQUEUED, wakeup.state)
        assertTrue(wakeup.constraints.requiresCharging()) // a wake-up hint only; the gate decides
        assertEquals(NetworkType.NOT_REQUIRED, wakeup.constraints.requiredNetworkType)
        val backstop = rulesWork(RulesWakeup.BACKSTOP).single()
        assertEquals(androidx.work.WorkInfo.State.ENQUEUED, backstop.state)
        assertFalse(backstop.constraints.requiresCharging()) // fires even at an 80 % hold
        assertTrue(engine.downloadCalls.isEmpty())
    }

    @Test
    fun wifiDeferralWakesOnUnmeteredNetwork() = runTest {
        initTestWorkManager()
        settingsFlow.value = DownloadSettings(wifiOnly = true, whileChargingOnly = false)
        val wm = WorkManager.getInstance(context)
        val workerDeps = DownloadDeps(
            taskDao, libraryDao, engine, EngineInitializer(engine), vault, publisher, stagingRoot, cookiesTmpDir,
            foreground = {}, settings = { settingsFlow.value },
            deviceNow = { DeviceConditions(unmetered = false, pluggedIn = false) },
            onDeferred = { RulesWakeup.arm(wm, it) },
        )
        val taskId = insertTask("https://youtube.com/watch?v=a", "youtube.com")

        workerWith(taskId, workerDeps).doWork()

        assertEquals("Waiting for Wi-Fi", taskDao.byId(taskId)?.statusLine)
        val wakeup = rulesWork(RulesWakeup.WAKEUP).single()
        assertEquals(NetworkType.UNMETERED, wakeup.constraints.requiredNetworkType)
        assertFalse(wakeup.constraints.requiresCharging())
    }

    @Test
    fun wakeupAndBackstopBodiesReconcileQueuedRows() = runTest {
        lateinit var queue: DownloadQueue
        val wakeDeps = DownloadDeps(
            taskDao, libraryDao, engine, EngineInitializer(engine), vault, publisher, stagingRoot, cookiesTmpDir,
            settings = { settingsFlow.value }, // deviceNow: plugged in and on Wi-Fi, so the rules are met
            reconcileQueued = { queue.reconcileQueued() },
        )
        WorkManagerTestInitHelper.initializeTestWorkManager(
            context,
            Configuration.Builder()
                .setExecutor(SynchronousExecutor())
                .setWorkerFactory(DownloadWorkerFactory { wakeDeps })
                .build(),
        )
        val wm = WorkManager.getInstance(context)
        val driver = assertNotNull(WorkManagerTestInitHelper.getTestDriver(context))
        settingsFlow.value = DownloadSettings(wifiOnly = false, whileChargingOnly = true)
        queue = DownloadQueue(context, taskDao, settingsFlow, engine) { wm }
        // Deferred by the gate (or a pause → resume race): Queued, no work.
        val deferred = addTask(TaskState.Queued, "Waiting for charging", createdAt = 1)
        RulesWakeup.arm(wm, UnmetRules(charging = true, wifi = false))

        for (name in listOf(RulesWakeup.WAKEUP, RulesWakeup.BACKSTOP)) {
            wm.cancelUniqueWork(DownloadWorker.uniqueName(deferred)).result.get() // no work again
            val id = rulesWork(name).single { !it.state.isFinished }.id
            driver.setAllConstraintsMet(id)
            driver.setInitialDelayMet(id)
            // A CoroutineWorker runs on its own dispatcher even with the synchronous executor.
            val deadline = System.currentTimeMillis() + 5_000
            while (!wm.getWorkInfoById(id).get()!!.state.isFinished && System.currentTimeMillis() < deadline) {
                Thread.sleep(10)
            }

            assertEquals(androidx.work.WorkInfo.State.SUCCEEDED, rulesWork(name).single { it.id == id }.state)
            assertEquals(androidx.work.WorkInfo.State.ENQUEUED, activeWork(deferred).state) // fresh download work
            if (name == RulesWakeup.WAKEUP) RulesWakeup.arm(wm, UnmetRules(charging = true, wifi = false))
        }
        assertTrue(engine.downloadCalls.isEmpty()) // never yt-dlp from a wake-up
    }

    /** Test WorkManager whose factory builds workers from [wakeDeps]; returns its test driver. */
    private fun initWakeupWorkManager(wakeDeps: () -> DownloadDeps): androidx.work.testing.TestDriver {
        WorkManagerTestInitHelper.initializeTestWorkManager(
            context,
            Configuration.Builder()
                .setExecutor(SynchronousExecutor())
                .setWorkerFactory(DownloadWorkerFactory(wakeDeps))
                .build(),
        )
        return assertNotNull(WorkManagerTestInitHelper.getTestDriver(context))
    }

    /** Lets [id] run now and waits for it: a CoroutineWorker runs on its own dispatcher. */
    private fun runRulesWork(driver: androidx.work.testing.TestDriver, id: java.util.UUID) {
        driver.setAllConstraintsMet(id)
        driver.setInitialDelayMet(id)
        val wm = WorkManager.getInstance(context)
        val deadline = System.currentTimeMillis() + 5_000
        while (!wm.getWorkInfoById(id).get()!!.state.isFinished && System.currentTimeMillis() < deadline) {
            Thread.sleep(10)
        }
        assertEquals(androidx.work.WorkInfo.State.SUCCEEDED, wm.getWorkInfoById(id).get()!!.state)
    }

    @Test
    fun wakeupWithNothingQueuedReturnsWithoutReArming() = runTest {
        var reconciles = 0
        val wakeDeps = DownloadDeps(
            taskDao, libraryDao, engine, EngineInitializer(engine), vault, publisher, stagingRoot, cookiesTmpDir,
            deviceNow = { unplugged }, settings = { settingsFlow.value },
            onDeferred = { RulesWakeup.arm(WorkManager.getInstance(context), it) },
            reconcileQueued = { reconciles++ },
        )
        val driver = initWakeupWorkManager { wakeDeps }
        settingsFlow.value = DownloadSettings(wifiOnly = false, whileChargingOnly = true)
        addTask(TaskState.Done, createdAt = 1)
        RulesWakeup.arm(WorkManager.getInstance(context), UnmetRules(charging = true, wifi = false))

        runRulesWork(driver, rulesWork(RulesWakeup.WAKEUP).single().id)

        assertEquals(0, reconciles)
        assertTrue(rulesWork(RulesWakeup.WAKEUP).all { it.state.isFinished }) // an idle wake-up just ends
    }

    @Test
    fun wakeupWhileStillUnpluggedReArmsOneSuccessorInsteadOfReconciling() = runTest {
        var reconciles = 0
        lateinit var wm: WorkManager
        val wakeDeps = DownloadDeps(
            taskDao, libraryDao, engine, EngineInitializer(engine), vault, publisher, stagingRoot, cookiesTmpDir,
            deviceNow = { unplugged }, settings = { settingsFlow.value },
            // Several download workers deferring at the same moment while this wake-up is RUNNING.
            onDeferred = { unmet ->
                kotlinx.coroutines.coroutineScope {
                    repeat(5) { launch(kotlinx.coroutines.Dispatchers.IO) { RulesWakeup.arm(wm, unmet) } }
                }
            },
            reconcileQueued = { reconciles++ },
        )
        val driver = initWakeupWorkManager { wakeDeps }
        wm = WorkManager.getInstance(context)
        settingsFlow.value = DownloadSettings(wifiOnly = false, whileChargingOnly = true)
        addTask(TaskState.Queued, "Waiting for charging", createdAt = 1)
        RulesWakeup.arm(wm, UnmetRules(charging = true, wifi = false))
        val first = rulesWork(RulesWakeup.WAKEUP).single().id

        runRulesWork(driver, first) // stale "charging" hint fired, but the phone is still unplugged

        assertEquals(0, reconciles) // no N download jobs that would only defer again
        val pending = rulesWork(RulesWakeup.WAKEUP).filterNot { it.state.isFinished }
        assertEquals(1, pending.size) // RUNNING → APPEND, serialized: exactly one successor
        assertTrue(pending.single().id != first)
        assertTrue(pending.single().constraints.requiresCharging())
        assertEquals(1, rulesWork(RulesWakeup.BACKSTOP).count { !it.state.isFinished })
        assertTrue(engine.downloadCalls.isEmpty())
    }

    @Test
    fun rulesWakeupsAreNotCountedAsDownloads() = runTest {
        initTestWorkManager()
        val wm = WorkManager.getInstance(context)
        RulesWakeup.arm(wm, UnmetRules(charging = true, wifi = true))

        // YtDlpDailyCheck.downloadsRunning looks at this tag.
        assertTrue(wm.getWorkInfosByTag(DownloadQueue.TAG).get().isEmpty())
        assertEquals(2, wm.getWorkInfosByTag(RulesWakeup.TAG).get().size)
    }

    @Test
    fun requeueRunningForConstraintsLeavesOtherStatesAlone() = runTest {
        initTestWorkManager()
        settingsFlow.value = DownloadSettings(wifiOnly = true, whileChargingOnly = true)
        val queued = addTask(TaskState.Queued, createdAt = 1)
        val paused = addTask(TaskState.Paused, "Paused", createdAt = 2)
        val done = addTask(TaskState.Done, "Saved to Library", createdAt = 3)
        val before = listOf(queued, paused, done).map { taskDao.byId(it) }
        val queue = DownloadQueue(context, taskDao, settingsFlow, engine) { WorkManager.getInstance(context) }

        assertEquals(emptyList(), queue.requeueRunningForConstraints(listOf(queued, paused, done, 999L)))

        assertEquals(before, listOf(queued, paused, done).map { taskDao.byId(it) })
        val wm = WorkManager.getInstance(context)
        listOf(queued, paused, done).forEach {
            assertTrue(wm.getWorkInfosForUniqueWork(DownloadWorker.uniqueName(it)).get().isEmpty())
        }
    }

    @Test
    fun relaxingLeavesRunningTaskAlone() = runTest {
        initTestWorkManager()
        settingsFlow.value = DownloadSettings(wifiOnly = false, whileChargingOnly = false)
        val taskId = addTask(TaskState.Running, statusLine = "45%")
        val queue = DownloadQueue(context, taskDao, settingsFlow, engine) { WorkManager.getInstance(context) }

        queue.reapplyConstraints(restartRunning = false)

        assertEquals(TaskState.Running, taskDao.byId(taskId)?.state)
        assertEquals("45%", taskDao.byId(taskId)?.statusLine)
        val wm = WorkManager.getInstance(context)
        assertTrue(wm.getWorkInfosForUniqueWork(DownloadWorker.uniqueName(taskId)).get().isEmpty())
    }

    @Test
    fun reconcileKeepsMatchingWorkAndFixesStaleOrMissingWork() = runTest {
        initTestWorkManager()
        settingsFlow.value = DownloadSettings(wifiOnly = true, whileChargingOnly = false)
        val queue = DownloadQueue(context, taskDao, settingsFlow, engine) { WorkManager.getInstance(context) }
        val info = parserShapedInfo("https://youtube.com/watch?v=abc")
        val matching = queue.enqueue(info, DownloadRequest(url = info.url, selection = Selection.Best, outputDir = "/x"))
        val orphan = addTask(TaskState.Queued, createdAt = 5) // e.g. a requeue whose enqueue never happened
        val matchingId = activeWork(matching).id

        queue.reconcileQueued() // nothing changed for `matching`: no re-enqueue
        assertEquals(matchingId, activeWork(matching).id)
        assertEquals(NetworkType.UNMETERED, activeWork(orphan).constraints.requiredNetworkType)

        // Setting changed while the process was dead: the next start's reconcile applies it.
        settingsFlow.value = DownloadSettings(wifiOnly = false, whileChargingOnly = false)
        queue.reconcileQueued()
        assertTrue(activeWork(matching).id != matchingId)
        assertEquals(NetworkType.CONNECTED, activeWork(matching).constraints.requiredNetworkType)
    }

    @Test
    fun replacementWaitsForReplacedWorkerToExit() = runTest {
        val taskId = insertTask("https://youtube.com/watch?v=abc", "youtube.com")
        val blocking = BlockingEngine(engine)
        blocking.nextPath = stagedFile(taskId, "Test Video [abc].mp4").absolutePath
        val workerDeps = depsWith(blocking)
        val old = launch { workerWith(taskId, workerDeps).doWork() }
        blocking.started.receive()

        val replacement = async { workerWith(taskId, workerDeps).doWork() }
        kotlinx.coroutines.delay(200) // real time not needed: the replacement can only be parked on the lock
        assertEquals(listOf("download"), blocking.events.toList())

        old.cancel()
        assertEquals(ListenableWorker.Result.success(), replacement.await())

        // The old run's kill came before the replacement's yt-dlp call, never after it.
        val events = blocking.events.toList()
        assertEquals("download", events.last())
        assertEquals(2, events.count { it == "download" })
        assertTrue(events.indexOf("cancel") in 1 until events.lastIndex)
        assertEquals(TaskState.Done, taskDao.byId(taskId)?.state)
    }

    @Test
    fun stopDuringCompleteStillFinishesAndReplacementDoesNotRedownload() = runTest {
        val taskId = insertTask("https://youtube.com/watch?v=abc", "youtube.com")
        val staged = stagedFile(taskId, "Test Video [abc].mp4")
        engine.enqueueDownloadResult(Result.success(staged.absolutePath))
        var job: kotlinx.coroutines.Job? = null
        val publishes = mutableListOf<File>()
        // REPLACE lands while publishing: row requeued, worker coroutine cancelled mid-publish.
        val replacingPublisher = object : Publisher {
            override suspend fun publish(file: File, kind: MediaKind, hidden: Boolean): String {
                taskDao.requeueIfRunning(taskId)
                assertNotNull(job).cancel()
                kotlinx.coroutines.yield()
                kotlinx.coroutines.delay(10)
                publishes += file
                return "content://media/external/video/1"
            }
        }
        job = launch { workerWith(taskId, depsWith(engine, replacingPublisher)).doWork() }
        job.join()

        val task = assertNotNull(taskDao.byId(taskId))
        assertEquals(TaskState.Done, task.state)
        assertNotNull(libraryDao.byId(assertNotNull(task.libraryItemId)))
        assertEquals(1, publishes.size)

        assertEquals(
            ListenableWorker.Result.success(),
            workerWith(taskId, depsWith(engine, replacingPublisher)).doWork(),
        )
        assertEquals(1, engine.downloadCalls.size)
        assertEquals(1, publishes.size)
    }

    @Test
    fun lateProgressTickDoesNotOverwriteRequeuedRow() = runTest {
        val taskId = addTask(TaskState.Queued)
        assertEquals(0, taskDao.setProgressIfRunning(taskId, 0.5f, "50%"))
        assertEquals("", taskDao.byId(taskId)?.statusLine)
        taskDao.markRunningIfQueued(taskId)
        assertEquals(1, taskDao.setProgressIfRunning(taskId, 0.5f, "50%"))
        assertEquals("50%", taskDao.byId(taskId)?.statusLine)
    }
}
