package app.unchuko.design

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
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
        rule.onNodeWithText("Song").assertIsOff()

        selected = true
        rule.onNodeWithText("Song").assertIsOn()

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
        rule.onNodeWithText("Clip").assertIsOn()
    }

    private fun labels(text: String): Pair<String?, String?> {
        val config = rule.onNodeWithText(text).fetchSemanticsNode().config
        return config.getOrNull(SemanticsActions.OnClick)?.label to config.getOrNull(SemanticsActions.OnLongClick)?.label
    }

    @Test
    fun cardClickLabelFollowsSelectionState() {
        var selectionMode by mutableStateOf(false)
        var selected by mutableStateOf(false)
        rule.setContent {
            UnchukoTheme {
                UVideoCard(
                    title = "Clip", meta = "", duration = "1:00", source = "YouTube", thumbnail = null,
                    onClick = {}, onLongClick = {}, selectionMode = selectionMode, selected = selected,
                    onLongClickLabel = "Select", onClickLabel = "Play",
                )
            }
        }
        assertEquals("Play" to "Select", labels("Clip"))
        selectionMode = true
        assertEquals("Select" to "Select", labels("Clip"))
        selected = true
        assertEquals("Deselect" to "Deselect", labels("Clip"))
        selectionMode = false
        assertEquals("Play" to "Select", labels("Clip"))
    }

    @Test
    fun rowClickLabelFollowsSelectionState() {
        var selectionMode by mutableStateOf(false)
        var selected by mutableStateOf(false)
        rule.setContent {
            UnchukoTheme {
                UVideoRow(
                    title = "Song", subtitle = "Artist", meta = "", source = "", thumbnail = null,
                    onClick = {}, onLongClick = {}, selectionMode = selectionMode, selected = selected,
                    onLongClickLabel = "Select", onClickLabel = "Play",
                )
            }
        }
        assertEquals("Play" to "Select", labels("Song"))
        selectionMode = true
        assertEquals("Select" to "Select", labels("Song"))
        selected = true
        assertEquals("Deselect" to "Deselect", labels("Song"))
    }
}
