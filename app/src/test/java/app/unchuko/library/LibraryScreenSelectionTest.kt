package app.unchuko.library

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ApplicationProvider
import app.unchuko.data.entities.LibraryItem
import app.unchuko.data.entities.MediaKind
import app.unchuko.data.settings.LibraryViewMode
import app.unchuko.data.settings.LibraryViewModes
import app.unchuko.design.UnchukoTheme
import app.unchuko.library.selection.LibrarySelectionTags
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, qualifiers = "w411dp-h891dp")
class LibraryScreenSelectionTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val dao = FakeLibraryDao(
        (1L..30L).map { libraryItem(it, "youtube.com") } +
            (40L..41L).map { libraryItem(it, "youtube.com", kind = MediaKind.Audio) },
    )
    private val modes = MutableStateFlow(LibraryViewModes())
    private val played = mutableListOf<Pair<Long, Boolean>>()

    private val noFiles = object : LibraryFileOps {
        override suspend fun hide(item: LibraryItem) = item.copy(isHidden = true)
        override suspend fun deleteFile(item: LibraryItem) {}
    }

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        startKoin { modules(module { single { LibraryImporter(context, dao) } }) } // ImportBanner
    }

    @After
    fun tearDown() = stopKoin()

    private fun show(): LibraryViewModel {
        val vm = LibraryViewModel(
            dao, noFiles,
            viewModes = modes,
            saveViewModes = { transform -> modes.value = transform(modes.value) },
        )
        compose.setContent {
            UnchukoTheme { LibraryScreen(vm, onPlay = { id, audio -> played += id to audio }) }
        }
        return vm
    }

    private fun longPress(title: String) = compose.onNodeWithText(title).performTouchInput { longClick() }

    private fun assertSelectionFlow() {
        longPress("Item 30")
        compose.onNodeWithText("1 selected").assertIsDisplayed()
        compose.onNodeWithText("Item 30").assertIsOn()
        compose.onNodeWithText("More").assertIsDisplayed()

        compose.onNodeWithText("Item 29").performClick() // tap toggles in selection mode, doesn't play
        compose.onNodeWithText("2 selected").assertIsDisplayed()
        compose.onNodeWithText("More").assertDoesNotExist()
        assertEquals(emptyList<Pair<Long, Boolean>>(), played)

        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithTag(LibrarySelectionTags.TopBar).assertDoesNotExist()
        compose.onNodeWithTag(LibrarySelectionTags.ActionBar).assertDoesNotExist()

        compose.onNodeWithText("Item 29").performClick() // out of selection mode a tap plays again
        assertEquals(listOf(29L to false), played)
    }

    @Test
    fun gridLongPressSelectsTapTogglesBackClears() {
        show()
        assertSelectionFlow()
    }

    @Test
    fun listLongPressSelectsTapTogglesBackClears() {
        modes.value = LibraryViewModes(videos = LibraryViewMode.List)
        show()
        assertSelectionFlow()
    }

    @Test
    fun moreOpensItemMenuAndAPickClearsTheSelection() {
        show()
        longPress("Item 30")
        compose.onNodeWithText("More").performClick()
        compose.mainClock.advanceTimeBy(1_000) // let the sheet finish sliding up
        compose.waitForIdle()
        compose.onNodeWithText("Share file").assertIsDisplayed()

        // Robolectric doesn't route injected touches into the sheet's window; invoke the row's click directly.
        compose.onNodeWithText("Play audio only").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()

        assertEquals(listOf(30L to true), played)
        compose.onNodeWithTag(LibrarySelectionTags.TopBar).assertDoesNotExist()
    }

    @Test
    fun segmentSwitchKeepsEachSegmentsOwnPosition() {
        show()
        scrollTo("Item 5")

        compose.onNodeWithText("Music").performClick()
        compose.onNodeWithText("Item 41").assertIsDisplayed()
        compose.onNodeWithText("Videos").performClick()

        compose.onNodeWithText("Item 5").assertIsDisplayed()
        compose.onNodeWithText("Item 30").assertDoesNotExist() // not carried back to the Music list's top
    }

    @Test
    fun gridListToggleKeepsTheFirstVisibleItem() {
        val vm = show()
        scrollTo("Item 5")

        compose.runOnUiThread { vm.toggleViewMode(0) }

        compose.waitForIdle()
        assertEquals(LibraryViewMode.List, modes.value.videos)
        compose.onNodeWithText("Item 5").assertIsDisplayed()
    }

    private fun scrollTo(title: String) {
        compose.onNodeWithTag(LIBRARY_ITEMS_TAG).performScrollToNode(hasText(title))
        compose.onNodeWithText(title).assertIsDisplayed()
    }
}
