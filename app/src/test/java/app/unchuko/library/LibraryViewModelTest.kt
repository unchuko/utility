package app.unchuko.library

import app.unchuko.data.entities.LibraryItem
import app.unchuko.data.entities.MediaKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LibraryViewModelTest {
    private val dispatcher = UnconfinedTestDispatcher()

    @Before fun setUp() = Dispatchers.setMain(dispatcher)
    @After fun tearDown() = Dispatchers.resetMain()

    private val noFiles = object : LibraryFileOps {
        override suspend fun hide(item: LibraryItem) = item.copy(isHidden = true)
        override suspend fun deleteFile(item: LibraryItem) {}
    }

    @Test
    fun foldersListOnlySitesPresent() = runTest {
        val dao = FakeLibraryDao(
            listOf(
                libraryItem(1, "youtube.com"),
                libraryItem(2, "instagram.com"),
                libraryItem(3, "youtube.com"),
                libraryItem(4, "tiktok.com", kind = MediaKind.Audio),
                libraryItem(5, "vimeo.com", hidden = true),
            )
        )
        val vm = LibraryViewModel(dao, noFiles)
        backgroundScope.launch(dispatcher) { vm.state.collect {} } // WhileSubscribed: needs a collector

        // Videos: only sites with visible videos, "All" first. No TikTok (audio only), no Vimeo (hidden).
        assertEquals(
            listOf(Folder(null, "All"), Folder("instagram.com", "Instagram"), Folder("youtube.com", "YouTube")),
            vm.state.value.folders,
        )
        assertEquals("3 videos · 300 MB · sorted by Recently added", vm.state.value.countLine)

        vm.selectSegment(1)
        assertEquals(listOf(Folder(null, "All"), Folder("tiktok.com", "TikTok")), vm.state.value.folders)
        assertEquals("1 song · 100 MB · sorted by Recently added", vm.state.value.countLine)

        // Selecting a folder filters the grid but keeps every folder chip.
        vm.selectSegment(0)
        vm.selectSite("youtube.com")
        assertEquals(listOf(3L, 1L), vm.state.value.items.map { it.id })
        assertEquals(3, vm.state.value.folders.size)
    }

    @Test
    fun selectSegmentKeepsQueryAndClearsSite() = runTest {
        val dao = FakeLibraryDao(listOf(libraryItem(1, "youtube.com"), libraryItem(2, "instagram.com")))
        val vm = LibraryViewModel(dao, noFiles)
        backgroundScope.launch(dispatcher) { vm.state.collect {} }

        vm.setQuery("cats")
        vm.selectSite("youtube.com")
        vm.selectSegment(1)

        assertEquals("cats", vm.state.value.query)
        assertEquals(null, vm.state.value.selectedSite)
    }

    @Test
    fun hideFailureFromAnyExceptionShowsMessage() = runTest {
        val dao = FakeLibraryDao(listOf(libraryItem(1, "imported")))
        val unsupported = object : LibraryFileOps {
            override suspend fun hide(item: LibraryItem): LibraryItem = throw UnsupportedOperationException("Delete not supported")
            override suspend fun deleteFile(item: LibraryItem) {}
        }
        val vm = LibraryViewModel(dao, unsupported)
        val messages = mutableListOf<String>()
        backgroundScope.launch(dispatcher) { vm.messages.collect { messages += it } }

        vm.hide(dao.byId(1)!!)

        assertEquals(listOf("Couldn't hide this file"), messages)
        assertEquals(false, dao.byId(1)!!.isHidden)
    }

    @Test
    fun deleteRemovesRowOnlyWhenFileIsGone() = runTest {
        val dao = FakeLibraryDao(listOf(libraryItem(1, "youtube.com"), libraryItem(2, "youtube.com")))
        val failing = object : LibraryFileOps {
            override suspend fun hide(item: LibraryItem) = item
            override suspend fun deleteFile(item: LibraryItem) {
                if (item.id == 2L) throw java.io.IOException("busy")
            }
        }
        val vm = LibraryViewModel(dao, failing)
        val messages = mutableListOf<String>()
        backgroundScope.launch(dispatcher) { vm.messages.collect { messages += it } }

        vm.delete(dao.byId(1)!!)
        vm.delete(dao.byId(2)!!)

        assertEquals(listOf(2L), dao.items.value.map { it.id })
        assertEquals(listOf("Couldn't delete this file"), messages)
    }
}
