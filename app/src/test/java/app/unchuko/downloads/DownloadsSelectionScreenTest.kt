package app.unchuko.downloads

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import app.unchuko.data.entities.DownloadTask
import app.unchuko.data.entities.TaskState
import app.unchuko.data.settings.DownloadSettings
import app.unchuko.design.UnchukoTheme
import app.unchuko.engine.DownloadErrorKind
import app.unchuko.engine.UpdateOutcome
import app.unchuko.library.selection.LibrarySelectionTags
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Downloads multi-select: no Edit, long-press selects, checkbox semantics, Back/tab clear, the bars and dialogs. */
// Native graphics: the rows clip to partly rounded shapes, and Robolectric's legacy Path can't hit-test those
// (touches on rows of a multi-row section would be dropped).
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], application = Application::class, qualifiers = "w411dp-h891dp")
class DownloadsSelectionScreenTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val calls = mutableListOf<String>()
    private val actions = object : DownloadActions {
        override suspend fun pause(id: Long) { calls += "pause $id" }
        override suspend fun resume(id: Long) { calls += "resume $id" }
        override suspend fun retry(id: Long) { calls += "retry $id" }
        override suspend fun cancel(id: Long) { calls += "cancel $id" }
        override suspend fun pauseAll() {}
        override suspend fun resumeAll() {}
        override suspend fun updateEngine(): UpdateOutcome = UpdateOutcome.UpToDate
        override suspend fun setWifiOnly(on: Boolean) {}
        override suspend fun setWhileCharging(on: Boolean) {}
    }

    private fun task(id: Long, state: TaskState, libraryItemId: Long? = null, errorKind: String? = null) = DownloadTask(
        id = id, url = "https://youtu.be/$id", title = "Video $id", site = "youtube.com", thumbnailUrl = null,
        requestJson = "{}", state = state, libraryItemId = libraryItemId, errorKind = errorKind, createdAt = 1_000 - id,
    )

    private val tasks = MutableStateFlow(
        listOf(
            task(1, TaskState.Running),
            task(2, TaskState.Failed, errorKind = DownloadErrorKind.Unknown.name),
            task(3, TaskState.Done, libraryItemId = 30),
            task(4, TaskState.Done, libraryItemId = 40),
        )
    )
    private val played = mutableListOf<Long>()
    private val composed = mutableListOf<String>()
    private fun composedRows() = composed.filter { it.startsWith("row ") }
    private var isCurrentTab by mutableStateOf(true)

    private fun show(): DownloadsViewModel {
        val vm = DownloadsViewModel(
            tasks = tasks,
            settings = flowOf(DownloadSettings()),
            videoBytes = flowOf(0L),
            musicBytes = flowOf(0L),
            deviceStorage = { null },
            actions = actions,
            onDeleteLibraryItem = { calls += "delete $it"; true },
        )
        compose.setContent {
            UnchukoTheme {
                CompositionLocalProvider(LocalDownloadsComposed provides { composed += it }) {
                    DownloadsScreen(vm, onOpenLogin = { _, _ -> }, onPlay = { played += it }, isCurrentTab = isCurrentTab)
                }
            }
        }
        compose.waitForIdle()
        return vm
    }

    private fun longPress(title: String) {
        compose.onNodeWithText(title).performTouchInput { longClick() }
        compose.waitForIdle()
    }

    private fun tap(text: String) {
        compose.onNodeWithText(text).performClick()
        compose.waitForIdle()
    }

    private fun tapInDialog(text: String) {
        compose.onNode(hasText(text) and hasAnyAncestor(isDialog())).performClick()
        compose.waitForIdle()
    }

    @Test
    fun theHeaderHasNoEditButton() {
        show()
        assertEquals(0, compose.onAllNodesWithText("Edit").fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithText("Done").fetchSemanticsNodes().size)
    }

    @Test
    fun longPressSelectsAndTapsToggleAsCheckboxes() {
        show()
        compose.onNodeWithTag(LibrarySelectionTags.TopBar).assertDoesNotExist()
        longPress("Video 3")
        compose.onNodeWithTag(LibrarySelectionTags.TopBar).assertIsDisplayed()
        compose.onNodeWithText("1 selected").assertIsDisplayed()
        compose.onNodeWithText("Video 3")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Checkbox))
            .assertIsOn()
        compose.onNodeWithText("Video 4").assertIsOff()

        // While selecting, a tap toggles instead of playing.
        tap("Video 4")
        compose.onNodeWithText("2 selected").assertIsDisplayed()
        compose.onNodeWithText("Video 4").assertIsOn()
        assertEquals(emptyList<Long>(), played)

        tap("Select all")
        compose.onNodeWithText("4 selected").assertIsDisplayed()
        tap("Deselect all")
        compose.onNodeWithTag(LibrarySelectionTags.TopBar).assertDoesNotExist()
    }

    @Test
    fun togglingOneRowRecomposesOnlyThatRow() {
        show()
        longPress("Video 3") // entering selection mode redraws every row (they all show a check)
        composed.clear()

        tap("Video 4")
        assertEquals(listOf("row 4"), composedRows())
        composed.clear()
        tap("Video 3")
        assertEquals(listOf("row 3"), composedRows())
    }

    @Test
    fun progressTicksDoNotChangeTheBars() {
        val vm = show()
        longPress("Video 1")
        val summary = vm.selectionSummary.value
        composed.clear()
        tasks.value = tasks.value.map { if (it.id == 1L) it.copy(progress = 0.4f, statusLine = "40%") else it }
        compose.waitForIdle()
        compose.onNodeWithText("40%").assertIsDisplayed()
        assertEquals(true, summary === vm.selectionSummary.value)
        // Only the ticking row redraws: the selection bars don't recompose.
        assertEquals(listOf("row 1"), composed)
    }

    @Test
    fun aRunningRowHasNoTapAndASelectedRowOneAction() {
        show()
        val running = compose.onNodeWithText("Video 1")
        running.assert(SemanticsMatcher.keyNotDefined(SemanticsActions.OnClick))
        assertEquals("Select", running.fetchSemanticsNode().config[SemanticsActions.OnLongClick].label)

        longPress("Video 1")
        compose.onNodeWithText("1 selected").assertIsDisplayed()
        val selected = compose.onNodeWithText("Video 1")
        selected.assert(SemanticsMatcher.keyNotDefined(SemanticsActions.OnLongClick))
        assertEquals("Deselect", selected.fetchSemanticsNode().config[SemanticsActions.OnClick].label)
    }

    @Test
    fun deleteFilesTooActsOnTheRowsTheDialogCounted() {
        show()
        longPress("Video 1")
        tap("Video 3")
        tap("Delete files")
        compose.onNodeWithText("1 in progress will be cancelled. 1 file stays in Library.").assertIsDisplayed()
        // Video 1 finishes while the dialog is up: the dialog said it would be cancelled, not that its file goes.
        tasks.value = tasks.value.map { if (it.id == 1L) it.copy(state = TaskState.Done, libraryItemId = 10) else it }
        compose.waitForIdle()
        tapInDialog("Delete files too")
        assertEquals(listOf("cancel 1", "delete 30", "cancel 3"), calls)
    }

    @Test
    fun backCancelAndLeavingTheTabEndTheSelection() {
        show()
        longPress("Video 3")
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
        compose.onNodeWithTag(LibrarySelectionTags.TopBar).assertDoesNotExist()

        longPress("Video 3")
        tap("Cancel")
        compose.onNodeWithTag(LibrarySelectionTags.TopBar).assertDoesNotExist()

        longPress("Video 3")
        isCurrentTab = false
        compose.waitForIdle()
        compose.onNodeWithTag(LibrarySelectionTags.TopBar).assertDoesNotExist()
    }

    @Test
    fun oneFailedRowOffersDetails() {
        show()
        longPress("Video 2")
        compose.onNodeWithText("Retry").assertIsDisplayed()
        tap("Details")
        compose.onNodeWithText("Try again").assertIsDisplayed()
        compose.onNodeWithTag(LibrarySelectionTags.TopBar).assertDoesNotExist()
    }

    @Test
    fun bulkRemoveConfirmsWithCountsAndDeletesFilesToo() {
        show()
        longPress("Video 1")
        tap("Video 3")
        tap("Video 4")
        compose.onNodeWithText("Cancel download").assertIsDisplayed()
        tap("Delete files")
        compose.onNodeWithText("Remove 3 downloads?").assertIsDisplayed()
        compose.onNodeWithText("1 in progress will be cancelled. 2 files stay in Library.").assertIsDisplayed()
        tapInDialog("Delete files too")
        assertEquals(listOf("cancel 1", "delete 30", "cancel 3", "delete 40", "cancel 4"), calls)
        compose.onNodeWithTag(LibrarySelectionTags.TopBar).assertDoesNotExist()
    }

    @Test
    fun oneRowKeepsTheSingleRowDialog() {
        show()
        longPress("Video 3")
        tap("Remove from list")
        compose.onNodeWithText("Remove \"Video 3\"?").assertIsDisplayed()
        compose.onNodeWithText("Delete file too").assertIsDisplayed()
        tapInDialog("Remove from list")
        assertEquals(listOf("cancel 3"), calls)
    }

    @Test
    fun bulkCancelOnlyCancelsInProgress() {
        tasks.value = tasks.value + task(5, TaskState.Queued)
        show()
        longPress("Video 1")
        tap("Video 5")
        tap("Cancel download")
        compose.onNodeWithText("Cancel 2 downloads?").assertIsDisplayed()
        tapInDialog("Cancel downloads")
        assertEquals(listOf("cancel 1", "cancel 5"), calls)
    }
}
