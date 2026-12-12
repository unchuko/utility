package app.unchuko.downloads

import app.unchuko.data.entities.DownloadTask
import app.unchuko.data.entities.TaskState
import app.unchuko.data.settings.DownloadSettings
import app.unchuko.design.components.ItemState
import app.unchuko.engine.DownloadErrorKind
import app.unchuko.engine.UpdateOutcome
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DownloadsViewModelTest {
    private val dispatcher = UnconfinedTestDispatcher()

    @Before fun setUp() = Dispatchers.setMain(dispatcher)
    @After fun tearDown() = Dispatchers.resetMain()

    private fun task(id: Long, state: TaskState, errorKind: String? = null) = DownloadTask(
        id = id,
        url = "https://youtu.be/$id",
        title = "Video $id",
        site = "youtube.com",
        thumbnailUrl = null,
        requestJson = "{}",
        state = state,
        errorKind = errorKind,
        createdAt = 100 - id,
    )

    @Test
    fun groupsTasksIntoSections() = runTest {
        val tasks = MutableStateFlow(
            listOf(
                task(1, TaskState.Running),
                task(2, TaskState.Queued),
                task(3, TaskState.Paused),
                task(4, TaskState.Failed, DownloadErrorKind.NeedsLogin.name),
                task(5, TaskState.Done),
            )
        )
        val vm = DownloadsViewModel(
            tasks = tasks,
            settings = flowOf(DownloadSettings(wifiOnly = true)),
            videoBytes = flowOf(0L),
            musicBytes = flowOf(0L),
            deviceStorage = { DeviceStorage(usedBytes = 10, totalBytes = 100) },
            actions = NoopActions,
        )
        backgroundScope.launch(dispatcher) { vm.state.collect {} } // WhileSubscribed: needs a collector

        val s = vm.state.value
        assertEquals(listOf(1L, 2L, 3L), s.inProgress.map { it.id })
        assertEquals(listOf(ItemState.Downloading, ItemState.Queued, ItemState.Paused), s.inProgress.map { it.state })
        assertEquals(listOf(4L), s.attention.map { it.id })
        assertEquals(DownloadErrorKind.NeedsLogin, s.attention.single().errorKind)
        assertEquals(listOf(5L), s.completed.map { it.id })
        assertEquals(true, s.wifiOnly)

        tasks.value = listOf(task(1, TaskState.Done))
        assertEquals(emptyList<Long>(), vm.state.value.inProgress.map { it.id })
        assertEquals(listOf(1L), vm.state.value.completed.map { it.id })
    }

    @Test
    fun failedRowTapOpensDetailsAndTryAgainRetries() = runTest {
        val retried = mutableListOf<Long>()
        val actions = object : DownloadActions by NoopActions {
            override suspend fun retry(id: Long) {
                retried += id
            }
        }
        val failed = task(7, TaskState.Failed, DownloadErrorKind.Unknown.name).copy(errorDetail = "ERROR: boom")
        val vm = DownloadsViewModel(
            tasks = flowOf(listOf(failed, task(8, TaskState.Failed, DownloadErrorKind.Unknown.name).copy(isHidden = true, errorDetail = "x"))),
            settings = flowOf(DownloadSettings()),
            videoBytes = flowOf(0L),
            musicBytes = flowOf(0L),
            deviceStorage = { null },
            actions = actions,
        )
        backgroundScope.launch(dispatcher) { vm.state.collect {} }
        val row = vm.state.value.attention.first { it.id == 7L }
        assertEquals("ERROR: boom", row.errorDetail)
        // Hidden rows never expose their (title-bearing) detail.
        assertEquals(null, vm.state.value.attention.first { it.id == 8L }.errorDetail)

        vm.onRowAction(row)
        assertEquals(7L, vm.detailsId.value)
        assertEquals(emptyList<Long>(), retried) // tap explains first, doesn't retry

        vm.retryFromDetails(7L)
        assertEquals(null, vm.detailsId.value)
        assertEquals(listOf(7L), retried)

        vm.onRowAction(row)
        vm.closeDetails()
        assertEquals(null, vm.detailsId.value)
    }

    @Test
    fun unavailableRowOpensDetailsAndCanBeRemovedNotRetried() = runTest {
        val retried = mutableListOf<Long>()
        val removed = mutableListOf<Long>()
        val actions = object : DownloadActions by NoopActions {
            override suspend fun retry(id: Long) {
                retried += id
            }
            override suspend fun cancel(id: Long) {
                removed += id
            }
        }
        val vm = DownloadsViewModel(
            tasks = flowOf(listOf(task(9, TaskState.Failed, DownloadErrorKind.Unavailable.name))),
            settings = flowOf(DownloadSettings()),
            videoBytes = flowOf(0L),
            musicBytes = flowOf(0L),
            deviceStorage = { null },
            actions = actions,
        )
        backgroundScope.launch(dispatcher) { vm.state.collect {} }
        val row = vm.state.value.attention.single()
        assertEquals(DownloadErrorKind.Unavailable, row.errorKind)

        vm.onRowAction(row)
        assertEquals(9L, vm.detailsId.value)
        vm.removeFromDetails(9L)

        assertEquals(emptyList<Long>(), retried)
        assertEquals(listOf(9L), removed)
        assertEquals(null, vm.detailsId.value)
    }

    private object NoopActions : DownloadActions {
        override suspend fun pause(id: Long) {}
        override suspend fun resume(id: Long) {}
        override suspend fun retry(id: Long) {}
        override suspend fun cancel(id: Long) {}
        override suspend fun pauseAll() {}
        override suspend fun resumeAll() {}
        override suspend fun updateEngine(): UpdateOutcome = UpdateOutcome.UpToDate
        override suspend fun setWifiOnly(on: Boolean) {}
        override suspend fun setWhileCharging(on: Boolean) {}
    }

    @Test
    fun bulkToggleResumesWhenAllPausedAndPausesOnMix() = runTest {
        val calls = mutableListOf<String>()
        val actions = object : DownloadActions by NoopActions {
            override suspend fun pauseAll() { calls += "pause" }
            override suspend fun resumeAll() { calls += "resume" }
        }
        val tasks = MutableStateFlow(listOf(task(1, TaskState.Paused), task(2, TaskState.Failed)))
        val vm = DownloadsViewModel(
            tasks = tasks,
            settings = flowOf(DownloadSettings()),
            videoBytes = flowOf(0L),
            musicBytes = flowOf(0L),
            deviceStorage = { DeviceStorage(0, 1) },
            actions = actions,
        )
        backgroundScope.launch(dispatcher) { vm.state.collect {} }
        assertEquals(BulkAction.ResumeAll, vm.state.value.bulkAction)
        vm.toggleAll()

        tasks.value = listOf(task(1, TaskState.Paused), task(3, TaskState.Running))
        assertEquals(BulkAction.PauseAll, vm.state.value.bulkAction)
        vm.toggleAll()

        assertEquals(listOf("resume", "pause"), calls)
    }

    @Test
    fun doubleTapOnBulkChipIsIgnoredWhileOneIsRunning() = runTest {
        val calls = mutableListOf<String>()
        var gate = CompletableDeferred<Unit>()
        val actions = object : DownloadActions by NoopActions {
            override suspend fun pauseAll() { calls += "pause"; gate.await() }
            override suspend fun resumeAll() { calls += "resume"; gate.await() }
        }
        val vm = DownloadsViewModel(
            tasks = MutableStateFlow(listOf(task(1, TaskState.Paused))),
            settings = flowOf(DownloadSettings()),
            videoBytes = flowOf(0L),
            musicBytes = flowOf(0L),
            deviceStorage = { DeviceStorage(0, 1) },
            actions = actions,
        )

        vm.toggleAll()
        vm.toggleAll() // second tap while resumeAll is still running: ignored
        assertEquals(listOf("resume"), calls)

        gate.complete(Unit)
        gate = CompletableDeferred()
        vm.toggleAll() // once finished, the chip works again
        assertEquals(listOf("resume", "resume"), calls)
        gate.complete(Unit)
    }

    @Test
    fun toggleWifiOnlyUsesStoredValueWithoutSubscriber() = runTest {
        val stored = MutableStateFlow(DownloadSettings(wifiOnly = true, whileChargingOnly = true))
        val actions = object : DownloadActions by NoopActions {
            override suspend fun setWifiOnly(on: Boolean) {
                stored.value = stored.value.copy(wifiOnly = on)
            }
            override suspend fun setWhileCharging(on: Boolean) {
                stored.value = stored.value.copy(whileChargingOnly = on)
            }
        }
        val vm = DownloadsViewModel(
            tasks = flowOf(emptyList()),
            settings = stored,
            videoBytes = flowOf(0L),
            musicBytes = flowOf(0L),
            deviceStorage = { DeviceStorage(0, 1) },
            actions = actions,
        )
        // No state collector: vm.state.value is the default, not the stored settings.

        vm.toggleWifiOnly()
        assertEquals(false, stored.value.wifiOnly)
        vm.toggleWifiOnly()
        assertEquals(true, stored.value.wifiOnly)

        vm.toggleWhileCharging()
        assertEquals(false, stored.value.whileChargingOnly)
    }

    @Test
    fun deleteFilesTooDeletesTheLibraryItemThenRemovesTheRow() = runTest {
        val calls = mutableListOf<String>()
        val actions = object : DownloadActions by NoopActions {
            override suspend fun cancel(id: Long) { calls += "cancel $id" }
        }
        val vm = DownloadsViewModel(
            tasks = flowOf(listOf(task(10, TaskState.Done).copy(libraryItemId = 20))),
            settings = flowOf(DownloadSettings()),
            videoBytes = flowOf(0L),
            musicBytes = flowOf(0L),
            deviceStorage = { null },
            actions = actions,
            onDeleteLibraryItem = { calls += "delete $it"; true },
        )
        backgroundScope.launch(dispatcher) { vm.state.collect {} }

        vm.startSelection(10L)
        vm.removeSelection(deleteFiles = true)

        // File first: a row is only removed once its file is gone.
        assertEquals(listOf("delete 20", "cancel 10"), calls)
    }

    @Test
    fun removeFromListOnlyCancelsDownloadNotLibraryItem() = runTest {
        val cancelled = mutableListOf<Long>()
        val deleted = mutableListOf<Long>()
        val actions = object : DownloadActions by NoopActions {
            override suspend fun cancel(id: Long) { cancelled += id }
        }
        val vm = DownloadsViewModel(
            tasks = flowOf(listOf(task(10, TaskState.Done).copy(libraryItemId = 20))),
            settings = flowOf(DownloadSettings()),
            videoBytes = flowOf(0L),
            musicBytes = flowOf(0L),
            deviceStorage = { null },
            actions = actions,
            onDeleteLibraryItem = { deleted += it; true },
        )
        backgroundScope.launch(dispatcher) { vm.state.collect {} }

        vm.startSelection(10L)
        vm.removeSelection(deleteFiles = false)

        assertEquals(listOf(10L), cancelled)
        assertEquals(emptyList<Long>(), deleted)
    }

    @Test
    fun hiddenTaskShowsHiddenTitleAndMaskedMetadata() = runTest {
        val tasks = MutableStateFlow(
            listOf(
                task(1, TaskState.Done).copy(isHidden = true),
                task(2, TaskState.Done).copy(isHidden = false),
            )
        )
        val vm = DownloadsViewModel(
            tasks = tasks,
            settings = flowOf(DownloadSettings()),
            videoBytes = flowOf(0L),
            musicBytes = flowOf(0L),
            deviceStorage = { null },
            actions = NoopActions,
        )
        backgroundScope.launch(dispatcher) { vm.state.collect {} }

        val rows = vm.state.value.completed
        val hidden = rows.find { it.isHidden }!!
        val visible = rows.find { !it.isHidden }!!

        assertEquals("Unchuko", hidden.title)
        assertEquals(null, hidden.thumbnail)
        assertEquals("", hidden.site)
        assertEquals(true, hidden.isHidden)

        assertEquals("Video 2", visible.title)
        assertEquals("youtube.com", visible.site)
        assertEquals(false, visible.isHidden)
    }

    @Test
    fun hiddenNeedsLoginRowMasksSiteButOpensLoginForRealSite() = runTest {
        val tasks = flowOf(listOf(task(1, TaskState.Failed, DownloadErrorKind.NeedsLogin.name).copy(isHidden = true)))
        val vm = DownloadsViewModel(
            tasks = tasks,
            settings = flowOf(DownloadSettings()),
            videoBytes = flowOf(0L),
            musicBytes = flowOf(0L),
            deviceStorage = { null },
            actions = NoopActions,
        )
        backgroundScope.launch(dispatcher) { vm.state.collect {} }
        val events = mutableListOf<DownloadsEvent>()
        backgroundScope.launch(dispatcher) { vm.events.collect { events += it } }

        val row = vm.state.value.attention.single()
        assertEquals("", row.site)
        assertEquals("youtube.com", row.loginSite)

        vm.onRowAction(row)

        assertEquals(listOf<DownloadsEvent>(DownloadsEvent.OpenLogin("youtube.com", 1L)), events)
    }
}
