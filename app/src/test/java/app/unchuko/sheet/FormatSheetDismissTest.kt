package app.unchuko.sheet

import android.app.Application
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performSemanticsAction
import app.unchuko.design.UnchukoTheme
import app.unchuko.engine.FakeMediaEngine
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The share sheet's Download: queued first, then the sheet slides away, then the host finishes once. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class FormatSheetDismissTest {
    @get:Rule
    val compose = createComposeRule()

    private val engine = FakeMediaEngine().apply { setInfoFor("https://youtu.be/abc", sampleInfo()) }
    private val queue = RecordingEnqueuer()
    private val vm = FormatSheetViewModel(
        engine, PresetResolver(InMemoryPresetDao()) { 1L }, queue, freeSpace = { 41 * GIB }, io = UnconfinedTestDispatcher(),
    )

    private val events = mutableListOf<String>()

    private fun show(reduced: Boolean = false) {
        vm.load("https://youtu.be/abc")
        // Mirrors ShareActivity: both callbacks finish; each records how many items were queued at that moment.
        val actions = SheetActions(
            onClose = { events += "close:${queue.calls.size}" },
            onQueued = { events += "queued:${queue.calls.size}" },
            onSignIn = {},
            onImportCookies = {},
        )
        compose.setContent { UnchukoTheme(reducedMotion = reduced) { FormatSheet(vm, actions) } }
        compose.waitForIdle()
    }

    private fun tapDownload() {
        compose.onNode(hasText("Download") and hasClickAction()).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }

    @Test
    fun downloadEnqueuesBeforeTheSheetCloses() {
        show()
        tapDownload()
        assertEquals(1, queue.calls.size)
        assertEquals(listOf("close:1", "queued:1"), events)
    }

    @Test
    fun reducedMotionStillEnqueuesThenClosesOnce() {
        show(reduced = true)
        tapDownload()
        assertEquals(listOf("close:1", "queued:1"), events)
    }

    @Test
    fun closeDuringTheEnqueueEndsTheSheetOnceAndKeepsTheQueuedItems() {
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        val slow = object : app.unchuko.download.Enqueuer {
            override suspend fun enqueue(info: app.unchuko.engine.model.MediaInfo, request: app.unchuko.engine.DownloadRequest): Long {
                gate.await()
                return queue.enqueue(info, request)
            }
        }
        val vm = FormatSheetViewModel(
            engine, PresetResolver(InMemoryPresetDao()) { 1L }, slow, freeSpace = { 41 * GIB }, io = UnconfinedTestDispatcher(),
        )
        vm.load("https://youtu.be/abc")
        val actions = SheetActions(
            onClose = { events += "close:${queue.calls.size}" },
            onQueued = { events += "queued:${queue.calls.size}" },
            onSignIn = {},
            onImportCookies = {},
        )
        compose.setContent { UnchukoTheme { FormatSheet(vm, actions) } }
        compose.waitForIdle()
        tapDownload() // suspended in the enqueue
        compose.onNode(androidx.compose.ui.test.hasContentDescription("Close") and hasClickAction())
            .performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        gate.complete(Unit)
        compose.waitForIdle()

        assertEquals(1, queue.calls.size) // still queued
        assertEquals(listOf("close:0"), events) // ended once, by Close; onQueued is not called after that
    }
}
