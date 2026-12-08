package app.unchuko.design

import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performSemanticsAction
import app.unchuko.design.components.USheet
import androidx.compose.foundation.clickable
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SheetTest {

    @get:Rule
    val compose = createComposeRule()

    private var dismissed = 0
    private var picked = 0
    private var open by mutableStateOf(true)

    private fun show(reduced: Boolean = false) {
        compose.setContent {
            UnchukoTheme(reducedMotion = reduced) {
                if (open) {
                    USheet(onDismiss = { dismissed++; open = false }, skipPartiallyExpanded = true) {
                        Text("Pick", Modifier.testTag("pick").clickable { dismiss { picked++ } })
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun tap() {
        compose.onNodeWithTag("pick").performSemanticsAction(SemanticsActions.OnClick)
    }

    @Test
    fun dismissSlidesAwayThenRunsTheActionOnce() {
        show()
        compose.mainClock.autoAdvance = false
        tap()
        compose.mainClock.advanceTimeByFrame()
        tap() // a second tap mid-slide is ignored
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()

        assertEquals(1, picked)
        assertEquals(1, dismissed)
        compose.onNodeWithTag("pick").assertDoesNotExist()
    }

    @Test
    fun actionWaitsForTheSlide() {
        show()
        compose.mainClock.autoAdvance = false
        tap()
        compose.mainClock.advanceTimeByFrame()

        assertEquals(0, picked) // still sliding
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertEquals(1, picked)
    }

    @Test
    fun actionStillRunsWhenTheSheetIsRemovedMidSlide() {
        show()
        compose.mainClock.autoAdvance = false
        tap()
        compose.mainClock.advanceTimeByFrame()
        open = false // the parent drops the sheet before the slide ends
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()

        assertEquals(1, picked)
        assertEquals(1, dismissed)
    }

    @Test
    fun reducedMotionClosesOnTheSameFrame() {
        show(reduced = true)
        compose.mainClock.autoAdvance = false
        tap()

        assertEquals(1, picked)
        assertEquals(1, dismissed)
    }
}
