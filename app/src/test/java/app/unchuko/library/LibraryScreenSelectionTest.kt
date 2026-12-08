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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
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

    private fun show(reduced: Boolean = false): LibraryViewModel {
        val vm = LibraryViewModel(
            dao, noFiles,
            viewModes = modes,
            saveViewModes = { transform -> modes.value = transform(modes.value) },
        )
        compose.setContent {
            UnchukoTheme(reducedMotion = reduced) { LibraryScreen(vm, onPlay = { id, audio -> played += id to audio }) }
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

    private fun clickLabel(title: String): String? =
        compose.onNodeWithText(title).fetchSemanticsNode().config.getOrNull(SemanticsActions.OnClick)?.label

    private fun longClickLabel(title: String): String? =
        compose.onNodeWithText(title).fetchSemanticsNode().config.getOrNull(SemanticsActions.OnLongClick)?.label

    private fun assertClickLabelsFollowSelection() {
        assertEquals("Play", clickLabel("Item 30"))
        assertEquals("Select", longClickLabel("Item 30"))

        longPress("Item 30")
        compose.onNodeWithText("1 selected").assertIsDisplayed()
        assertEquals("Deselect", clickLabel("Item 30"))
        assertEquals("Deselect", longClickLabel("Item 30"))
        assertEquals("Select", clickLabel("Item 29"))
        assertEquals("Select", longClickLabel("Item 29"))

        compose.onNodeWithText("Item 29").performClick()
        assertEquals("Deselect", clickLabel("Item 29"))

        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithTag(LibrarySelectionTags.TopBar).assertDoesNotExist()
        assertEquals("Play", clickLabel("Item 30"))
    }

    @Test
    fun gridClickLabelsSayPlayOutsideAndSelectOrDeselectInSelectionMode() {
        show()
        assertClickLabelsFollowSelection()
    }

    @Test
    fun listClickLabelsSayPlayOutsideAndSelectOrDeselectInSelectionMode() {
        modes.value = LibraryViewModes(videos = LibraryViewMode.List)
        show()
        assertClickLabelsFollowSelection()
    }

    @Test
    fun gridListToggleIsAButtonWithA48dpTouchTarget() {
        show()
        compose.onNodeWithContentDescription("Show as list")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
    }

    @Test
    fun selectionOverlayLeavesNoSecondHeadingUnderneath() {
        show()
        // Collapse the big title so the small bar title (a heading) is up.
        repeat(2) { compose.onNodeWithTag(LIBRARY_ITEMS_TAG).performTouchInput { swipeUp() } }
        compose.waitForIdle()
        compose.onAllNodes(isHeading() and hasText("Library")).assertCountEquals(1)

        scrollTo("Item 20") // a semantics scroll: the title stays collapsed
        compose.onAllNodes(isHeading() and hasText("Library")).assertCountEquals(1)
        longPress("Item 20")
        compose.onNodeWithText("1 selected").assertIsDisplayed()

        compose.onAllNodes(isHeading() and hasText("Library")).assertCountEquals(0)
        compose.onAllNodes(isHeading()).assertCountEquals(1) // "1 selected"
    }

    @Test
    fun selectionBarsAnimateOutKeepingTheirCount() {
        val vm = show()
        compose.waitForIdle()
        compose.runOnIdle { vm.startSelection(1L) }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        compose.runOnIdle { vm.clearSelection() }
        compose.mainClock.advanceTimeBy(50)
        // Mid-exit the bar is still there and still reads its last count, not "0 selected".
        compose.onNodeWithTag(LibrarySelectionTags.TopBar).assertExists()
        compose.onNodeWithText("0 selected").assertDoesNotExist()
        compose.mainClock.advanceTimeBy(500)
        compose.onNodeWithTag(LibrarySelectionTags.TopBar).assertDoesNotExist()
        compose.onNodeWithTag(LibrarySelectionTags.ActionBar).assertDoesNotExist()
    }

    @Test
    fun selectionBarsIgnoreTapsWhileAnimatingOut() {
        val vm = show()
        compose.waitForIdle()
        compose.runOnIdle { vm.startSelection(1L) }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        compose.runOnIdle { vm.clearSelection() }
        compose.mainClock.advanceTimeBy(50)
        // Mid-exit: "Select all" is still on screen but must not bring the ended selection back.
        compose.onNode(hasText("Select all")).performSemanticsAction(SemanticsActions.OnClick)
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()

        assertEquals(false, vm.selectionMode.value)
        assertEquals(emptySet<Long>(), vm.selected.value)
        compose.onNodeWithTag(LibrarySelectionTags.TopBar).assertDoesNotExist()
    }

    @Test
    fun reducedMotionSelectionBarsAppearAndLeaveOnTheNextFrame() {
        val vm = show(reduced = true)
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        compose.runOnIdle { vm.startSelection(1L) }
        compose.mainClock.advanceTimeByFrame()
        compose.onNodeWithTag(LibrarySelectionTags.TopBar).assertIsDisplayed()
        compose.runOnIdle { vm.clearSelection() }
        repeat(2) { compose.mainClock.advanceTimeByFrame() } // no 200 ms exit: gone within a couple of frames
        compose.onNodeWithTag(LibrarySelectionTags.TopBar).assertDoesNotExist()
    }

    private fun toggleViewMidway(reduced: Boolean) {
        val vm = show(reduced)
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        compose.runOnIdle { vm.toggleViewMode(0) }
        repeat(3) { compose.mainClock.advanceTimeByFrame() }
    }

    /** Grid ↔ list swaps in place (only the items fade in), so the chips row never fades or doubles. */
    @Test
    fun gridAndListSwapInPlace() {
        toggleViewMidway(reduced = false)
        compose.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.TestTag, LIBRARY_ITEMS_TAG)).assertCountEquals(1)
        compose.mainClock.advanceTimeBy(600)
        compose.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.TestTag, LIBRARY_ITEMS_TAG)).assertCountEquals(1)
    }

    /** Videos ↔ Music still fades through: mid-way both segments' views are composed, then only the new one. */
    @Test
    fun segmentSwitchFadesThrough() {
        val vm = show(false)
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        compose.runOnIdle { vm.selectSegment(1) }
        repeat(3) { compose.mainClock.advanceTimeByFrame() }
        compose.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.TestTag, LIBRARY_ITEMS_TAG)).assertCountEquals(2)
        compose.mainClock.advanceTimeBy(600)
        compose.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.TestTag, LIBRARY_ITEMS_TAG)).assertCountEquals(1)
    }

    @Test
    fun reducedMotionSwapsGridAndListAtOnce() {
        toggleViewMidway(reduced = true)
        compose.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.TestTag, LIBRARY_ITEMS_TAG)).assertCountEquals(1)
    }

    private fun scrollTo(title: String) {
        compose.onNodeWithTag(LIBRARY_ITEMS_TAG).performScrollToNode(hasText(title))
        compose.onNodeWithText(title).assertIsDisplayed()
    }
}
