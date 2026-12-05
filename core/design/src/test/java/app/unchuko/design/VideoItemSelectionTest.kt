package app.unchuko.design

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import app.unchuko.design.components.SelectionTags
import app.unchuko.design.components.UVideoCard
import app.unchuko.design.components.UVideoRow
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class VideoItemSelectionTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    fun rowShowsTitleSubtitleAndMetaAndTaps() {
        var taps = 0
        rule.setContent {
            UnchukoTheme {
                UVideoRow(
                    title = "Lo-fi beats",
                    subtitle = "Chill Channel · 3:05",
                    meta = "M4A · 4 MB",
                    source = "Imported",
                    thumbnail = null,
                    onClick = { taps++ },
                )
            }
        }
        rule.onNodeWithText("Lo-fi beats").assertIsDisplayed()
        rule.onNodeWithText("Chill Channel · 3:05").assertIsDisplayed()
        rule.onNodeWithText("M4A · 4 MB").assertIsDisplayed()
        rule.onNodeWithText("Imported").assertIsDisplayed()
        rule.onNodeWithTag(SelectionTags.Indicator).assertDoesNotExist()
        rule.onNodeWithText("Lo-fi beats").performClick()
        assertEquals(1, taps)
    }

    @Test
    fun rowIndicatorShowsOnlyInSelectionMode() {
        var selectionMode by mutableStateOf(false)
        var selected by mutableStateOf(false)
        rule.setContent {
            UnchukoTheme {
                UVideoRow(
                    title = "Song", subtitle = "Artist", meta = "", source = "", thumbnail = null,
                    onClick = {}, selectionMode = selectionMode, selected = selected,
                )
            }
        }
        rule.onNodeWithTag(SelectionTags.Indicator).assertDoesNotExist()

        selectionMode = true
        rule.onNodeWithTag(SelectionTags.Indicator, useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithText("Song").assertIsNotSelected()

        selected = true
        rule.onNodeWithText("Song").assertIsSelected()

        selectionMode = false
        rule.onNodeWithTag(SelectionTags.Indicator, useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun cardIndicatorShowsOnlyInSelectionMode() {
        var selectionMode by mutableStateOf(false)
        rule.setContent {
            UnchukoTheme {
                UVideoCard(
                    title = "Clip", meta = "MP4 · 20 MB", duration = "1:00", source = "YouTube", thumbnail = null,
                    onClick = {}, selectionMode = selectionMode, selected = true,
                )
            }
        }
        rule.onNodeWithTag(SelectionTags.Indicator, useUnmergedTree = true).assertDoesNotExist()

        selectionMode = true
        rule.onNodeWithTag(SelectionTags.Indicator, useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithText("Clip").assertIsSelected()
    }
}
