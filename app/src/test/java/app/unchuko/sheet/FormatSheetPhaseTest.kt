package app.unchuko.sheet

import android.app.Application
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import app.unchuko.design.UnchukoTheme
import app.unchuko.engine.DownloadErrorKind
import app.unchuko.engine.FakeMediaEngine
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Loading → formats fades through (old phase still on screen mid-way); reduced motion swaps on the next frame. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class FormatSheetPhaseTest {
    @get:Rule
    val compose = createComposeRule()

    private val engine = FakeMediaEngine().apply { setInfoFor("https://youtu.be/abc", sampleInfo()) }
    private val vm = FormatSheetViewModel(
        engine, PresetResolver(InMemoryPresetDao()) { 1L }, RecordingEnqueuer(), freeSpace = { 41 * GIB },
        io = UnconfinedTestDispatcher(),
    )
    private val actions = SheetActions(onClose = {}, onQueued = {}, onSignIn = {}, onImportCookies = {})
    private val download = hasText("Download") and hasClickAction()
    private val spinner = SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo)

    private fun loadWhileShown(reduced: Boolean) {
        compose.setContent { UnchukoTheme(reducedMotion = reduced) { FormatSheet(vm, actions) } }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        vm.load("https://youtu.be/abc")
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeByFrame()
    }

    @Test
    fun formatsFadeInAfterTheLoadingPhaseFadesOut() {
        loadWhileShown(reduced = false)
        // Mid fade-through both phases are composed; afterwards only the formats remain.
        compose.onNode(spinner).assertExists()
        compose.onNode(download).assertExists()
        compose.mainClock.advanceTimeBy(600)
        compose.onNode(spinner).assertDoesNotExist()
        compose.onNode(download).assertExists()
    }

    @Test
    fun reducedMotionShowsFormatsOnTheNextFrame() {
        loadWhileShown(reduced = true)
        compose.onNode(spinner).assertDoesNotExist()
        compose.onNode(download).assertExists()
    }

    @Test
    fun phaseKeepsItsOwnData() {
        assertEquals(SheetPhase.Loading, SheetPhase.of(SheetState()))
        assertEquals(SheetPhase.Error(DownloadErrorKind.Unsupported), SheetPhase.of(SheetState(loading = false, error = DownloadErrorKind.Unsupported)))
        assertTrue(SheetPhase.of(SheetState(loading = false, info = sampleInfo())) is SheetPhase.Formats)
    }
}
