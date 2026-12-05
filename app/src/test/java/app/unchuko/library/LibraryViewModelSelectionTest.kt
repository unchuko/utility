package app.unchuko.library

import app.unchuko.data.entities.LibraryItem
import app.unchuko.data.entities.MediaKind
import app.unchuko.library.selection.LibraryPlayback
import app.unchuko.library.selection.SelectionPlayTarget
import app.unchuko.library.selection.playerPlayback
import app.unchuko.player.PlayerConnector
import app.unchuko.player.PlayerController
import app.unchuko.player.QueueAddResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LibraryViewModelSelectionTest {
    private val dispatcher = UnconfinedTestDispatcher()

    @Before fun setUp() = Dispatchers.setMain(dispatcher)
    @After fun tearDown() = Dispatchers.resetMain()

    private val noFiles = object : LibraryFileOps {
        override suspend fun hide(item: LibraryItem) = item.copy(isHidden = true)
        override suspend fun deleteFile(item: LibraryItem) {}
    }

    private class FakePlayback(var loaded: Boolean = false) : LibraryPlayback {
        val played = mutableListOf<List<Long>>()
        val appended = mutableListOf<List<Long>>()
        override fun playQueue(items: List<LibraryItem>) {
            played += items.map { it.id }
            loaded = true
        }
        /** Forced outcome for the next addToQueue (null: append everything). */
        var result: QueueAddResult? = null
        val removed = mutableListOf<Long>()
        override fun addToQueue(items: List<LibraryItem>): QueueAddResult {
            if (!loaded) return QueueAddResult.NothingLoaded
            result?.let { return it }
            appended += items.map { it.id }
            return QueueAddResult.Added(items.size)
        }
        override fun removeFromQueue(ids: Set<Long>) {
            removed += ids
        }
    }

    // Videos 1..4 (on screen newest first: 4, 3, 2, 1), songs 10, 11.
    private fun dao() = FakeLibraryDao(
        listOf(
            libraryItem(1, "youtube.com", title = "Cats one"),
            libraryItem(2, "instagram.com", title = "Dogs"),
            libraryItem(3, "youtube.com", title = "Cats two"),
            libraryItem(4, "youtube.com", title = "Birds"),
            libraryItem(10, "youtube.com", kind = MediaKind.Audio),
            libraryItem(11, "youtube.com", kind = MediaKind.Audio),
        )
    )

    private fun kotlinx.coroutines.test.TestScope.collected(vm: LibraryViewModel): MutableList<String> {
        val messages = mutableListOf<String>()
        backgroundScope.launch(dispatcher) { vm.state.collect {} }
        backgroundScope.launch(dispatcher) { vm.messages.collect { messages += it } }
        return messages
    }

    @Test
    fun longPressEntersSelectionAndTogglesExit() = runTest {
        val vm = LibraryViewModel(dao(), noFiles)
        collected(vm)
        assertFalse(vm.selectionMode.value)

        vm.startSelection(3)
        assertTrue(vm.selectionMode.value)
        assertEquals(setOf(3L), vm.selected.value)

        vm.toggleSelection(1)
        assertEquals(setOf(3L, 1L), vm.selected.value)
        vm.toggleSelection(3)
        vm.toggleSelection(1)
        assertEquals(emptySet<Long>(), vm.selected.value)
        assertFalse(vm.selectionMode.value)
    }

    @Test
    fun selectAllTakesOnlyVisibleItemsAndClearExits() = runTest {
        val vm = LibraryViewModel(dao(), noFiles)
        collected(vm)
        vm.selectSite("youtube.com")
        vm.startSelection(4)

        vm.selectAll()
        assertEquals(setOf(4L, 3L, 1L), vm.selected.value)

        vm.clearSelection()
        assertFalse(vm.selectionMode.value)
    }

    @Test
    fun searchPrunesSelectionToVisibleIds() = runTest {
        val vm = LibraryViewModel(dao(), noFiles)
        collected(vm)
        vm.selectAll()
        assertEquals(setOf(1L, 2L, 3L, 4L), vm.selected.value)

        vm.setQuery("cats")
        assertEquals(setOf(1L, 3L), vm.selected.value)

        vm.selectSite("instagram.com") // nothing selected is visible: leaves selection mode
        assertFalse(vm.selectionMode.value)
    }

    @Test
    fun segmentChangeClearsSelection() = runTest {
        val vm = LibraryViewModel(dao(), noFiles)
        collected(vm)
        vm.startSelection(2)

        vm.selectSegment(1)

        assertFalse(vm.selectionMode.value)
        vm.selectAll()
        assertEquals(setOf(11L, 10L), vm.selected.value)
    }

    @Test
    fun playUsesOnScreenOrderNotTapOrder() = runTest {
        val playback = FakePlayback()
        val vm = LibraryViewModel(dao(), noFiles, playback = playback)
        collected(vm)
        val opened = mutableListOf<SelectionPlayTarget>()
        backgroundScope.launch(dispatcher) { vm.openPlayer.collect { opened += it } }

        vm.startSelection(1)
        vm.toggleSelection(4)
        vm.toggleSelection(2)
        vm.playSelection()

        assertEquals(listOf(listOf(4L, 2L, 1L)), playback.played)
        assertEquals(listOf<SelectionPlayTarget>(SelectionPlayTarget.Video(4)), opened)
        assertFalse(vm.selectionMode.value)
    }

    @Test
    fun playingSongsOpensNowPlaying() = runTest {
        val playback = FakePlayback()
        val vm = LibraryViewModel(dao(), noFiles, playback = playback)
        collected(vm)
        val opened = mutableListOf<SelectionPlayTarget>()
        backgroundScope.launch(dispatcher) { vm.openPlayer.collect { opened += it } }

        vm.selectSegment(1)
        vm.selectAll()
        vm.playSelection()

        assertEquals(listOf(listOf(11L, 10L)), playback.played)
        assertEquals(listOf<SelectionPlayTarget>(SelectionPlayTarget.NowPlaying), opened)
    }

    @Test
    fun addToQueueAppendsOrPlaysWhenNothingLoaded() = runTest {
        val playback = FakePlayback(loaded = true)
        val vm = LibraryViewModel(dao(), noFiles, playback = playback)
        val messages = collected(vm)

        vm.startSelection(3)
        vm.toggleSelection(4)
        vm.addSelectionToQueue()
        assertEquals(listOf(listOf(4L, 3L)), playback.appended)
        assertEquals(listOf("Added 2 to the queue"), messages)
        assertFalse(vm.selectionMode.value)

        val idle = FakePlayback(loaded = false)
        val vm2 = LibraryViewModel(dao(), noFiles, playback = idle)
        collected(vm2)
        vm2.startSelection(2)
        vm2.addSelectionToQueue()
        assertEquals(listOf(listOf(2L)), idle.played)
    }

    @Test
    fun deleteReportsPartialFailures() = runTest {
        val dao = dao()
        val removed = mutableListOf<Long>()
        val failing = object : LibraryFileOps {
            override suspend fun hide(item: LibraryItem) = item
            override suspend fun deleteFile(item: LibraryItem) {
                if (item.id == 2L) throw SecurityException("not ours")
            }
        }
        val vm = LibraryViewModel(dao, failing, onDeleted = { removed += it })
        val messages = collected(vm)

        vm.selectAll()
        vm.deleteSelection()

        assertEquals(listOf("Deleted 3 · 1 couldn't be deleted"), messages)
        assertEquals(listOf(2L, 10L, 11L), dao.items.value.map { it.id })
        assertEquals(listOf(4L, 3L, 1L), removed)
        assertFalse(vm.selectionMode.value)
        assertFalse(vm.selectionBusy.value)
    }

    @Test
    fun deleteAllFailing() = runTest {
        val failing = object : LibraryFileOps {
            override suspend fun hide(item: LibraryItem) = item
            override suspend fun deleteFile(item: LibraryItem) = throw java.io.IOException("busy")
        }
        val vm = LibraryViewModel(dao(), failing)
        val messages = collected(vm)

        vm.startSelection(1)
        vm.toggleSelection(2)
        vm.deleteSelection()

        assertEquals(listOf("Couldn't delete 2 files"), messages)
    }

    @Test
    fun hideCollectsFailuresAndPersistsTheRest() = runTest {
        val dao = dao()
        val saved = mutableListOf<Long>()
        val someFail = object : LibraryFileOps {
            override suspend fun hide(item: LibraryItem): LibraryItem {
                if (item.id == 3L) throw UnsupportedOperationException("Delete not supported")
                return item.copy(isHidden = true)
            }
            override suspend fun deleteFile(item: LibraryItem) {}
        }
        val vm = LibraryViewModel(dao, someFail, saveHidden = { saved += it.id; dao.update(it) })
        val messages = collected(vm)

        vm.selectSite("youtube.com")
        vm.selectAll()
        vm.hideSelection()

        assertEquals(listOf(4L, 1L), saved)
        assertEquals(listOf("Hid 2 · 1 couldn't be hidden"), messages)
        assertEquals(listOf(3L), vm.state.value.items.map { it.id }) // hidden ones left the YouTube folder
    }

    @Test
    fun bulkActionIsBusyUntilDoneAndIgnoresRepeats() = runTest {
        val gate = CompletableDeferred<Unit>()
        val slow = object : LibraryFileOps {
            override suspend fun hide(item: LibraryItem) = item
            override suspend fun deleteFile(item: LibraryItem) = gate.await()
        }
        val vm = LibraryViewModel(dao(), slow)
        val messages = collected(vm)

        vm.startSelection(1)
        vm.deleteSelection()
        assertTrue(vm.selectionBusy.value)
        assertFalse(vm.selectionMode.value) // the UI leaves selection mode at once

        vm.startSelection(2)
        vm.deleteSelection() // ignored while busy; selection stays
        assertTrue(vm.selectionMode.value)

        gate.complete(Unit)
        assertFalse(vm.selectionBusy.value)
        assertEquals(listOf("Deleted 1"), messages)
    }

    @Test
    fun addToQueueReportsDuplicatesAndMixedKinds() = runTest {
        val playback = FakePlayback(loaded = true)
        val vm = LibraryViewModel(dao(), noFiles, playback = playback)
        val messages = collected(vm)

        playback.result = QueueAddResult.AlreadyQueued
        vm.startSelection(3)
        vm.addSelectionToQueue()
        playback.result = QueueAddResult.MixedKinds
        vm.startSelection(4)
        vm.addSelectionToQueue()

        assertEquals(listOf("Already in queue", "Can't mix videos and music in one queue"), messages)
        assertEquals(emptyList<List<Long>>(), playback.played) // nothing replaced the queue
    }

    @Test
    fun duplicateAddWithTheRealPlayerQueuesEachIdOnce() = runTest {
        val pending = PlayerConnector { _ -> } // never connects: the queue state is all there is
        val controller = PlayerController(FakeLibraryDao(), pending, this)
        val dao = dao()
        val vm = LibraryViewModel(dao, noFiles, playback = playerPlayback(controller))
        val messages = collected(vm)
        controller.play(dao.byId(4)!!, queue = listOf(dao.byId(4)!!, dao.byId(3)!!))

        vm.startSelection(3)
        vm.toggleSelection(2)
        vm.addSelectionToQueue()

        assertEquals(listOf(4L, 3L, 2L), controller.queue.value.map { it.id })
        assertEquals(listOf("Added 1 to the queue"), messages)
    }

    @Test
    fun hideAndDeleteTakeItemsOutOfThePlayQueue() = runTest {
        val playback = FakePlayback(loaded = true)
        val failing = object : LibraryFileOps {
            override suspend fun hide(item: LibraryItem): LibraryItem {
                if (item.id == 2L) throw java.io.IOException("busy")
                return item.copy(isHidden = true)
            }
            override suspend fun deleteFile(item: LibraryItem) {}
        }
        val dao = dao()
        val vm = LibraryViewModel(dao, failing, playback = playback)
        collected(vm)

        vm.hide(dao.byId(1)!!) // single Hide
        vm.startSelection(3)
        vm.toggleSelection(2) // fails: stays queued
        vm.hideSelection()
        vm.delete(dao.byId(4)!!) // single Delete

        assertEquals(listOf(1L, 3L, 4L), playback.removed)
    }
}
