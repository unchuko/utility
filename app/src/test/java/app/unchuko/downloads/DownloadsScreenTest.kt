package app.unchuko.downloads

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import app.unchuko.data.entities.DownloadTask
import app.unchuko.data.entities.TaskState
import app.unchuko.data.settings.DownloadSettings
import app.unchuko.design.UnchukoTheme
import app.unchuko.design.components.CollapsingTitleTags
import app.unchuko.engine.UpdateOutcome
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Downloads is a LazyColumn: sections and rows render lazily, and the large title still collapses over it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class DownloadsScreenTest {
    @get:Rule
    val compose = createComposeRule()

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

    private fun task(id: Long, state: TaskState) = DownloadTask(
        id = id, url = "https://youtu.be/$id", title = "Video $id", site = "youtube.com", thumbnailUrl = null,
        requestJson = "{}", state = state, createdAt = 1_000 - id,
    )

    private fun show(tasks: List<DownloadTask>) = show(flowOf(tasks))

    private val played = mutableListOf<Long>()

    private fun show(tasks: Flow<List<DownloadTask>>) {
        val vm = DownloadsViewModel(
            tasks = tasks,
            settings = flowOf(DownloadSettings()),
            videoBytes = flowOf(0L),
            musicBytes = flowOf(0L),
            deviceStorage = { null },
            actions = NoopActions,
        )
        compose.setContent {
            UnchukoTheme { DownloadsScreen(vm, onOpenLogin = { _, _ -> }, onPlay = { played += it }) }
        }
        compose.waitForIdle()
    }

    @Test
    fun tappingAFinishedRowPlaysIt() {
        show(listOf(task(1, TaskState.Done).copy(libraryItemId = 42), task(2, TaskState.Running)))
        compose.onNodeWithText("Video 1").performClick()
        compose.waitForIdle()
        assertEquals(listOf(42L), played)
        // A running row's body doesn't act (only its own button pauses).
        compose.onNodeWithText("Video 2").performClick()
        compose.waitForIdle()
        assertEquals(listOf(42L), played)
    }

    @Test
    fun rendersSectionsLazilyAndScrollsToTheEnd() {
        show(listOf(task(1, TaskState.Running)) + (2L..80L).map { task(it, TaskState.Done) })

        compose.onNodeWithText("IN PROGRESS · 1").assertIsDisplayed()
        compose.onNodeWithText("COMPLETED").assertIsDisplayed()
        compose.onNodeWithText("Video 1").assertIsDisplayed()
        // Lazy: rows far below the fold aren't composed.
        assertEquals(0, compose.onAllNodesWithText("Video 80").fetchSemanticsNodes().size)

        // 2 headers + 80 rows: the last row is item 81.
        compose.onNodeWithTag(DOWNLOADS_LIST_TAG).performScrollToIndex(81)
        compose.onNodeWithText("Video 80").assertIsDisplayed()
    }

    @Test
    fun emptySectionsAreSkipped() {
        show(listOf(task(1, TaskState.Done)))
        compose.onNodeWithText("COMPLETED").assertIsDisplayed()
        assertEquals(0, compose.onAllNodesWithText("NEEDS ATTENTION").fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithText("IN PROGRESS · 0").fetchSemanticsNodes().size)
    }

    @Test
    fun aSectionAddedAboveShowsAtTheTop() {
        val tasks = MutableStateFlow((1L..30L).map { task(it, TaskState.Done) })
        show(tasks)
        compose.onNodeWithText("COMPLETED").assertIsDisplayed()

        tasks.value = listOf(task(99, TaskState.Running)) + tasks.value
        compose.waitForIdle()
        compose.onNodeWithText("IN PROGRESS · 1").assertIsDisplayed()
        compose.onNodeWithText("Video 99").assertIsDisplayed()
    }

    @Test
    fun largeTitleCollapsesOverTheLazyListAndChipsStayPinned() {
        show((1L..60L).map { task(it, TaskState.Done) })
        compose.onNodeWithTag(CollapsingTitleTags.SmallTitle).assertDoesNotExist()
        compose.onNodeWithTag(CollapsingTitleTags.BigTitle).assertIsDisplayed()

        compose.onNodeWithTag(DOWNLOADS_LIST_TAG).performTouchInput { swipeUp() }
        compose.waitForIdle()

        compose.onNodeWithTag(CollapsingTitleTags.SmallTitle).assertIsDisplayed()
        compose.onNodeWithTag(CollapsingTitleTags.Pinned).assertIsDisplayed()
        compose.onNodeWithText("Wi-Fi only").assertIsDisplayed()
        assertTrue(compose.onAllNodesWithText("Downloads").fetchSemanticsNodes().size == 1)

        compose.onNodeWithTag(DOWNLOADS_LIST_TAG).performTouchInput { swipeDown() }
        compose.onNodeWithTag(DOWNLOADS_LIST_TAG).performTouchInput { swipeDown() }
        compose.waitForIdle()
        compose.onNodeWithTag(CollapsingTitleTags.SmallTitle).assertDoesNotExist()
        compose.onNodeWithTag(CollapsingTitleTags.BigTitle).assertIsDisplayed()
    }
}
