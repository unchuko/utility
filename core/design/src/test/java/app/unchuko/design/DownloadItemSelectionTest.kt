package app.unchuko.design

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
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.performSemanticsAction
import app.unchuko.design.components.ItemState
import app.unchuko.design.components.SelectionTags
import app.unchuko.design.components.UDownloadItem
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class DownloadItemSelectionTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    fun selectionModeShowsTheCheckAndReadsAsACheckbox() {
        var selectionMode by mutableStateOf(false)
        var selected by mutableStateOf(false)
        var taps = 0
        var longPresses = 0
        rule.setContent {
            UnchukoTheme {
                UDownloadItem(
                    title = "Clip", status = "Saved to Library", state = ItemState.Done, progress = null,
                    thumbnail = null, onAction = {}, onClick = { taps++ }, onLongClick = { longPresses++ },
                    selectionMode = selectionMode, selected = selected,
                )
            }
        }
        rule.onNodeWithTag(SelectionTags.Indicator, useUnmergedTree = true).assertDoesNotExist()
        rule.onNodeWithText("Clip").performClick()
        rule.onNodeWithText("Clip").performTouchInput { longClick() }
        assertEquals(1, taps)
        assertEquals(1, longPresses)

        selectionMode = true
        rule.onNodeWithTag(SelectionTags.Indicator, useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithText("Clip")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Checkbox))
            .assertIsOff()
        selected = true
        rule.onNodeWithText("Clip").assertIsOn()
    }

    @Test
    fun aLongPressOnlyRowHasNoTapAction() {
        var longPresses = 0
        rule.setContent {
            UnchukoTheme {
                UDownloadItem(
                    title = "Running", status = "40%", state = ItemState.Downloading, progress = 0.4f,
                    thumbnail = null, onAction = {}, onLongClick = { longPresses++ }, onLongClickLabel = "Select",
                )
            }
        }
        val row = rule.onNodeWithText("Running")
        row.assert(SemanticsMatcher.keyNotDefined(SemanticsActions.OnClick))
        assertEquals("Select", row.fetchSemanticsNode().config[SemanticsActions.OnLongClick].label)
        row.performTouchInput { longClick() }
        assertEquals(1, longPresses)
        row.performSemanticsAction(SemanticsActions.OnLongClick)
        assertEquals(2, longPresses)
    }

    @Test
    fun whileSelectingTheRowOffersOneToggleAction() {
        rule.setContent {
            UnchukoTheme {
                UDownloadItem(
                    title = "Clip", status = "", state = ItemState.Downloading, progress = null, thumbnail = null,
                    onAction = {}, onClick = {}, onLongClick = null, selectionMode = true, selected = false,
                )
            }
        }
        val row = rule.onNodeWithText("Clip")
        row.assert(SemanticsMatcher.keyNotDefined(SemanticsActions.OnLongClick))
        assertEquals("Select", row.fetchSemanticsNode().config[SemanticsActions.OnClick].label)
    }
}
