package app.unchuko.design

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import app.unchuko.design.components.USearchField
import app.unchuko.design.components.USearchTrailing
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SearchFieldTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun clearButtonAppearsWithTextAndEmptiesField() {
        var query by mutableStateOf("")
        compose.setContent {
            UnchukoTheme {
                USearchField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = "Search",
                    leadingIcon = UIcons.Search,
                    trailing = USearchTrailing.Clear,
                    modifier = Modifier.testTag("field"),
                )
            }
        }

        compose.onNodeWithContentDescription("Clear search").assertDoesNotExist()
        compose.onNodeWithContentDescription("Paste").assertDoesNotExist()

        val emptyHeight = compose.onNodeWithTag("field").getBoundsInRoot().height
        compose.onNode(hasSetTextAction()).performTextInput("cats")
        assertEquals("cats", query)
        // Showing the clear button must not change the field's height.
        assertEquals(emptyHeight, compose.onNodeWithTag("field").getBoundsInRoot().height)

        compose.onNodeWithContentDescription("Clear search")
            .assertIsDisplayed()
            .assertWidthIsAtLeast(44.dp)
            .assertHeightIsAtLeast(44.dp)
            .performClick()

        compose.waitForIdle()
        assertEquals("", query)
        compose.onNodeWithContentDescription("Clear search").assertDoesNotExist()
    }

    @Test
    fun pasteModeKeepsPasteButton() {
        var pasted = 0
        compose.setContent {
            UnchukoTheme {
                USearchField(value = "abc", onValueChange = {}, trailing = USearchTrailing.Paste { pasted++ })
            }
        }

        compose.onNodeWithContentDescription("Clear search").assertDoesNotExist()
        compose.onNodeWithContentDescription("Paste").performClick()
        assertEquals(1, pasted)
    }
}
