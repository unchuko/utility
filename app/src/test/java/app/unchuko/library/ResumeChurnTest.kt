package app.unchuko.library

import app.unchuko.data.entities.LibraryItem
import app.unchuko.home.ClipboardWatcher
import app.unchuko.home.FakeClipboard
import app.unchuko.home.HomeState
import app.unchuko.home.HomeViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Test

/** Playback saves the resume position every few seconds: Library and Home lists must not re-emit for it. */
@OptIn(ExperimentalCoroutinesApi::class)
class ResumeChurnTest {
    private val dispatcher = UnconfinedTestDispatcher()

    @Before fun setUp() = Dispatchers.setMain(dispatcher)
    @After fun tearDown() = Dispatchers.resetMain()

    private val noFiles = object : LibraryFileOps {
        override suspend fun hide(item: LibraryItem) = item.copy(isHidden = true)
        override suspend fun deleteFile(item: LibraryItem) {}
    }

    @Test
    fun libraryStateIgnoresResumeOnlyChanges() = runTest {
        val dao = FakeLibraryDao(listOf(libraryItem(1, "youtube.com"), libraryItem(2, "vimeo.com")))
        val vm = LibraryViewModel(dao, noFiles)
        val states = mutableListOf<LibraryState>()
        backgroundScope.launch(dispatcher) { vm.state.collect { states += it } }
        val before = vm.state.value
        val emitted = states.size

        dao.setResume(1, 5_000)
        dao.setResume(1, 10_000)

        assertEquals(emitted, states.size)
        assertSame(before, vm.state.value)

        // A real change still shows.
        dao.update(dao.byId(2)!!.copy(title = "Renamed"))
        assertEquals(emitted + 1, states.size)
        assertEquals("Renamed", vm.state.value.items.first { it.id == 2L }.title)
    }

    @Test
    fun selectionActionsUseTheNewestResumePosition() = runTest {
        val dao = FakeLibraryDao(listOf(libraryItem(1, "youtube.com")))
        var hidden: LibraryItem? = null
        val vm = LibraryViewModel(dao, noFiles, saveHidden = { hidden = it })
        backgroundScope.launch(dispatcher) { vm.state.collect {} }

        dao.setResume(1, 42_000)
        assertEquals(0L, vm.state.value.items.single().resumePositionMs) // not re-emitted
        vm.hide(vm.state.value.items.single())

        // Hiding writes the whole row: it must not roll the saved position back.
        assertEquals(42_000L, hidden!!.resumePositionMs)
    }

    @Test
    fun homeRowsIgnoreResumeOnlyChangesButFollowStartAndFinish() = runTest {
        val dao = FakeLibraryDao(
            listOf(libraryItem(1, "youtube.com", resumeMs = 3_000), libraryItem(2, "vimeo.com"))
        )
        val vm = HomeViewModel(dao, ClipboardWatcher(FakeClipboard()))
        val states = mutableListOf<HomeState>()
        backgroundScope.launch(dispatcher) { vm.state.collect { states += it } }
        assertEquals(listOf(1L), vm.state.value.continueWatching.map { it.id })
        assertEquals(listOf(2L, 1L), vm.state.value.recentlyAdded.map { it.id })
        val emitted = states.size

        dao.setResume(1, 8_000)
        assertEquals(emitted, states.size)

        // Starting another item, or finishing one (position back to 0), still updates the row.
        dao.setResume(2, 1_000)
        assertEquals(listOf(2L, 1L), vm.state.value.continueWatching.map { it.id })
        dao.setResume(1, 0)
        assertEquals(listOf(2L), vm.state.value.continueWatching.map { it.id })
    }

    @Test
    fun homeRowsAreCappedAtTwenty() = runTest {
        val dao = FakeLibraryDao((1L..30L).map { libraryItem(it, "youtube.com", resumeMs = it * 1_000) })
        val vm = HomeViewModel(dao, ClipboardWatcher(FakeClipboard()))
        backgroundScope.launch(dispatcher) { vm.state.collect {} }

        assertEquals((30L downTo 11L).toList(), vm.state.value.recentlyAdded.map { it.id })
        assertEquals((30L downTo 11L).toList(), vm.state.value.continueWatching.map { it.id })
    }
}
