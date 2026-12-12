package app.unchuko.downloads

import app.unchuko.data.entities.DownloadTask
import app.unchuko.data.entities.TaskState
import app.unchuko.data.settings.DownloadSettings
import app.unchuko.engine.DownloadErrorKind
import app.unchuko.engine.UpdateOutcome
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Downloads multi-select: long-press selection, the bulk actions and their summary messages. */
@OptIn(ExperimentalCoroutinesApi::class)
class DownloadsSelectionViewModelTest {
    private val dispatcher = UnconfinedTestDispatcher()

    @Before fun setUp() = Dispatchers.setMain(dispatcher)
    @After fun tearDown() = Dispatchers.resetMain()

    private fun task(id: Long, state: TaskState, errorKind: String? = null, libraryItemId: Long? = null) = DownloadTask(
        id = id, url = "https://youtu.be/$id", title = "Video $id", site = "youtube.com", thumbnailUrl = null,
        requestJson = "{}", state = state, errorKind = errorKind, libraryItemId = libraryItemId, createdAt = 100 - id,
    )

    private class RecordingActions : DownloadActions {
        val calls = mutableListOf<String>()
        var cancelGate: CompletableDeferred<Unit>? = null
        override suspend fun pause(id: Long) { calls += "pause $id" }
        override suspend fun resume(id: Long) { calls += "resume $id" }
        override suspend fun retry(id: Long) { calls += "retry $id" }
        override suspend fun cancel(id: Long) {
            cancelGate?.await()
            calls += "cancel $id"
        }
        override suspend fun pauseAll() {}
        override suspend fun resumeAll() {}
        override suspend fun updateEngine(): UpdateOutcome = UpdateOutcome.UpToDate
        override suspend fun setWifiOnly(on: Boolean) {}
        override suspend fun setWhileCharging(on: Boolean) {}
    }

    private val tasks = MutableStateFlow(
        listOf(
            task(1, TaskState.Running),
            task(2, TaskState.Paused),
            task(3, TaskState.Failed, DownloadErrorKind.Unknown.name),
            task(4, TaskState.Failed, DownloadErrorKind.Unavailable.name),
            task(5, TaskState.Done, libraryItemId = 50),
            task(6, TaskState.Done, libraryItemId = 60),
            task(7, TaskState.Done), // its Library item is gone already
        )
    )
    private val actions = RecordingActions()
    private val deleted = mutableListOf<Long>()
    private var deleteWorks: (Long) -> Boolean = { true }
    private val events = mutableListOf<DownloadsEvent>()

    private fun TestScope.vm(): DownloadsViewModel {
        val vm = DownloadsViewModel(
            tasks = tasks,
            settings = flowOf(DownloadSettings()),
            videoBytes = flowOf(0L),
            musicBytes = flowOf(0L),
            deviceStorage = { null },
            actions = actions,
            onDeleteLibraryItem = { id -> deleted += id; deleteWorks(id) },
        )
        backgroundScope.launch(dispatcher) { vm.state.collect {} }
        backgroundScope.launch(dispatcher) { vm.selectionSummary.collect {} }
        backgroundScope.launch(dispatcher) { vm.events.collect { events += it } }
        return vm
    }

    private fun messages() = events.filterIsInstance<DownloadsEvent.Message>().map { it.text }

    @Test
    fun longPressStartsSelectionAndTapToggles() = runTest {
        val vm = vm()
        assertFalse(vm.selectionMode.value)
        assertNull(vm.selectionSummary.value)

        vm.startSelection(5)
        assertTrue(vm.selectionMode.value)
        assertEquals(setOf(5L), vm.selected.value)

        vm.toggleSelection(1)
        vm.toggleSelection(5)
        assertEquals(setOf(1L), vm.selected.value)

        vm.toggleSelection(1) // the last one off ends selection mode
        assertFalse(vm.selectionMode.value)
    }

    @Test
    fun selectAllTakesEveryRowAndClearEnds() = runTest {
        val vm = vm()
        vm.startSelection(3)
        vm.selectAll()
        assertEquals((1L..7L).toSet(), vm.selected.value)
        assertTrue(vm.selectionSummary.value!!.allSelected)

        vm.clearSelection()
        assertFalse(vm.selectionMode.value)
        assertNull(vm.selectionSummary.value)
    }

    @Test
    fun rowsThatLeaveTheListAreDroppedFromTheSelection() = runTest {
        val vm = vm()
        vm.startSelection(1)
        vm.toggleSelection(5)
        // 5 was deleted elsewhere (or hidden): it leaves the list and the selection.
        tasks.value = tasks.value.filter { it.id != 5L }
        assertEquals(setOf(1L), vm.selected.value)
        // 1 finishing keeps it (same row, now in Completed).
        tasks.value = tasks.value.map { if (it.id == 1L) it.copy(state = TaskState.Done) else it }
        assertEquals(setOf(1L), vm.selected.value)
        tasks.value = tasks.value.filter { it.id != 1L }
        assertFalse(vm.selectionMode.value)
    }

    @Test
    fun summaryCountsByKindAndIgnoresProgressTicks() = runTest {
        val vm = vm()
        vm.startSelection(1)
        vm.toggleSelection(3)
        vm.toggleSelection(4)
        vm.toggleSelection(5)
        val summary = vm.selectionSummary.value!!
        assertEquals(4, summary.count)
        assertEquals(1, summary.active)
        assertEquals(1, summary.files)
        assertEquals(1, summary.retryable)
        assertEquals(
            listOf(
                DownloadSelectionAction.CancelDownload,
                DownloadSelectionAction.RemoveFromList,
                DownloadSelectionAction.DeleteFiles,
                DownloadSelectionAction.Retry,
            ),
            summary.actions,
        )

        val emitted = mutableListOf<DownloadSelectionSummary?>()
        backgroundScope.launch(dispatcher) { vm.selectionSummary.collect { emitted += it } }
        tasks.value = tasks.value.map { if (it.id == 1L) it.copy(progress = 0.5f, statusLine = "50%") else it }
        assertEquals(1, emitted.size) // only the replayed value: the tick didn't re-emit
    }

    @Test
    fun removeCancelsRunningRowsAndKeepsFiles() = runTest {
        val vm = vm()
        vm.startSelection(1)
        vm.toggleSelection(3)
        vm.toggleSelection(5)
        vm.removeSelection(deleteFiles = false)

        assertEquals(listOf("cancel 1", "cancel 3", "cancel 5"), actions.calls)
        assertEquals(emptyList<Long>(), deleted)
        assertFalse(vm.selectionMode.value)
        assertEquals(emptyList<String>(), messages())
    }

    @Test
    fun deleteFilesNeverDeletesARunningDownloadsFileAndReportsFailures() = runTest {
        deleteWorks = { it != 60L }
        val vm = vm()
        vm.selectAll()
        vm.removeSelection(deleteFiles = true)

        // Only finished rows with a Library item delete files; running/paused are cancelled.
        assertEquals(listOf(50L, 60L), deleted)
        // 6's file couldn't be deleted: its row stays (no orphan file without a row).
        assertEquals(
            listOf("cancel 1", "cancel 2", "cancel 3", "cancel 4", "cancel 5", "cancel 7"),
            actions.calls,
        )
        assertEquals(listOf("Deleted 1 · 1 couldn't be deleted"), messages())
    }

    @Test
    fun cancelOnlyCancelsTheRowsInProgress() = runTest {
        val vm = vm()
        vm.startSelection(1)
        vm.toggleSelection(2)
        vm.toggleSelection(5)
        vm.cancelSelection()
        assertEquals(listOf("cancel 1", "cancel 2"), actions.calls)
        assertEquals(emptyList<Long>(), deleted)
        assertFalse(vm.selectionMode.value)
    }

    @Test
    fun retryRetriesOnlyRetryableFailures() = runTest {
        val vm = vm()
        vm.selectAll()
        vm.retrySelection()
        assertEquals(listOf("retry 3"), actions.calls)
    }

    @Test
    fun detailsOpensTheSheetForASingleFailedRow() = runTest {
        val vm = vm()
        vm.startSelection(4)
        assertEquals(listOf(DownloadSelectionAction.RemoveFromList, DownloadSelectionAction.Details), vm.selectionSummary.value!!.actions)
        vm.showSelectionDetails()
        assertEquals(4L, vm.detailsId.value)
        assertFalse(vm.selectionMode.value)

        vm.closeDetails()
        vm.startSelection(5) // not a failed row: no details
        vm.showSelectionDetails()
        assertNull(vm.detailsId.value)
    }

    @Test
    fun aSecondBulkActionWhileOneRunsIsIgnored() = runTest {
        val gate = CompletableDeferred<Unit>()
        actions.cancelGate = gate
        val vm = vm()
        vm.startSelection(5)
        vm.removeSelection(deleteFiles = false)
        assertTrue(vm.selectionBusy.value)

        vm.startSelection(6)
        vm.removeSelection(deleteFiles = true)
        vm.retrySelection()
        assertEquals(setOf(6L), vm.selected.value) // ignored: the selection stays for later
        assertEquals(emptyList<Long>(), deleted)

        gate.complete(Unit)
        assertFalse(vm.selectionBusy.value)
        assertEquals(listOf("cancel 5"), actions.calls)
    }

    @Test
    fun aFailedRowTapKeepsItsDetailsPath() = runTest {
        val vm = vm()
        val failed = vm.state.value.attention.first { it.id == 3L }
        vm.onRowAction(failed)
        assertEquals(3L, vm.detailsId.value)
        assertFalse(vm.selectionMode.value)
    }

    @Test
    fun aCancelConfirmedAfterTheDownloadFinishedLeavesItAlone() = runTest {
        val vm = vm()
        vm.startSelection(1)
        vm.toggleSelection(2)
        val snapshot = vm.snapshotSelection()!!
        assertEquals(2, snapshot.summary.active)
        tasks.value = tasks.value.map { if (it.id == 1L) it.copy(state = TaskState.Done, libraryItemId = 10) else it }

        vm.cancel(snapshot)
        assertEquals(listOf("cancel 2"), actions.calls)
        assertEquals(listOf("Cancelled 1 · 1 already finished"), messages())
    }

    @Test
    fun deleteFilesTooOnlyDeletesTheFilesTheDialogCounted() = runTest {
        val vm = vm()
        vm.startSelection(1)
        vm.toggleSelection(5)
        val snapshot = vm.snapshotSelection()!!
        assertEquals(1, snapshot.summary.files)
        // 1 finishes while the dialog is up; 5 is deleted elsewhere.
        tasks.value = tasks.value
            .map { if (it.id == 1L) it.copy(state = TaskState.Done, libraryItemId = 10) else it }
            .filter { it.id != 5L }

        vm.remove(snapshot, deleteFiles = true)
        assertEquals(emptyList<Long>(), deleted) // 1's file was never said to go; 5 is gone already
        assertEquals(listOf("cancel 1"), actions.calls)
    }

    @Test
    fun aRowThatLeftTheListCannotBeSelected() = runTest {
        val vm = vm()
        vm.startSelection(99)
        assertFalse(vm.selectionMode.value)
    }

    @Test
    fun messagesForAlreadyFinished() {
        assertNull(alreadyFinishedMessage(2, 0))
        assertEquals("Already finished", alreadyFinishedMessage(0, 1))
        assertEquals("2 already finished", alreadyFinishedMessage(0, 2))
    }
}
