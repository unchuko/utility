package app.unchuko.library

import app.unchuko.data.settings.LibraryViewMode
import app.unchuko.data.settings.LibraryViewModes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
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
class LibraryViewModeTest {
    private val dispatcher = UnconfinedTestDispatcher()

    @Before fun setUp() = Dispatchers.setMain(dispatcher)
    @After fun tearDown() = Dispatchers.resetMain()

    private val noFiles = object : LibraryFileOps {
        override suspend fun hide(item: app.unchuko.data.entities.LibraryItem) = item
        override suspend fun deleteFile(item: app.unchuko.data.entities.LibraryItem) {}
    }

    @Test
    fun toggleSwitchesOnlyTheCurrentSegment() = runTest {
        val stored = MutableStateFlow(LibraryViewModes())
        val vm = LibraryViewModel(
            FakeLibraryDao(emptyList()), noFiles,
            viewModes = stored,
            saveViewModes = { transform -> stored.value = transform(stored.value) },
        )
        backgroundScope.launch(dispatcher) { vm.viewModes.collect {} }

        assertEquals(LibraryViewModes(LibraryViewMode.Grid, LibraryViewMode.List), vm.viewModes.value)

        vm.toggleViewMode(0) // Videos
        assertEquals(LibraryViewModes(LibraryViewMode.List, LibraryViewMode.List), vm.viewModes.value)

        vm.selectSegment(1)
        vm.toggleViewMode(1) // Music
        assertEquals(LibraryViewModes(LibraryViewMode.List, LibraryViewMode.Grid), vm.viewModes.value)
        assertEquals(LibraryViewMode.Grid, vm.viewModes.value?.forSegment(1))
        assertEquals(LibraryViewMode.List, vm.viewModes.value?.forSegment(0))
    }

    @Test
    fun toggleUsesTheSegmentOnScreenNotTheLatestTap() = runTest {
        val stored = MutableStateFlow(LibraryViewModes())
        val vm = LibraryViewModel(
            FakeLibraryDao(emptyList()), noFiles,
            viewModes = stored,
            saveViewModes = { transform -> stored.value = transform(stored.value) },
        )
        backgroundScope.launch(dispatcher) { vm.viewModes.collect {} }

        vm.selectSegment(1) // Music tapped, but the screen still shows Videos when the toggle lands
        vm.toggleViewMode(0)

        assertEquals(LibraryViewModes(LibraryViewMode.List, LibraryViewMode.List), stored.value)
    }
}
