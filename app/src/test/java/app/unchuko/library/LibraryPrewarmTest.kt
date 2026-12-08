package app.unchuko.library

import android.app.Application
import androidx.compose.ui.test.junit4.createComposeRule
import app.unchuko.data.entities.LibraryItem
import app.unchuko.data.settings.LibraryViewModes
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** F14: the Library's list is loaded while another tab shows, without composing the Library page. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class LibraryPrewarmTest {
    @get:Rule
    val compose = createComposeRule()

    private val noFiles = object : LibraryFileOps {
        override suspend fun hide(item: LibraryItem) = item
        override suspend fun deleteFile(item: LibraryItem) {}
    }

    private fun vm() = LibraryViewModel(
        FakeLibraryDao(listOf(libraryItem(1, "youtube.com", title = "Clip"))), noFiles,
        viewModes = MutableStateFlow(LibraryViewModes()),
        saveViewModes = {},
    )

    @Test
    fun withoutPrewarmTheListIsNotLoaded() {
        val vm = vm()
        compose.setContent { }
        compose.waitForIdle()
        assertTrue(vm.state.value.items.isEmpty())
        assertNull(vm.viewModes.value)
    }

    @Test
    fun prewarmLoadsTheList() {
        val vm = vm()
        compose.setContent { PrewarmLibrary(vm) }
        compose.waitForIdle()
        compose.waitUntil(2_000) { vm.state.value.items.isNotEmpty() }
        assertEquals(listOf("Clip"), vm.state.value.items.map { it.title })
    }

    @Test
    fun prewarmReadsTheViewModeSoTheFirstFrameHasAGridOrList() {
        val vm = vm()
        compose.setContent { PrewarmLibrary(vm) }
        compose.waitUntil(2_000) { vm.viewModes.value != null }
        assertEquals(LibraryViewModes(), vm.viewModes.value)
    }
}
