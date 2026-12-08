package app.unchuko.design

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import app.unchuko.design.components.Tab
import app.unchuko.design.components.UButton
import app.unchuko.design.components.UChip
import app.unchuko.design.components.UFormatRow
import app.unchuko.design.components.UListRow
import app.unchuko.design.components.UTabBar
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ComponentsTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun formatRowTogglesSelection() {
        var isSelected by mutableStateOf(false)
        var toggleCallCount = 0

        composeTestRule.setContent {
            UnchukoTheme {
                UFormatRow(
                    title = "1080p",
                    detail = "MP4",
                    size = "125 MB",
                    selected = isSelected,
                    onToggle = {
                        toggleCallCount++
                        isSelected = !isSelected
                    }
                )
            }
        }

        // Initially no "Selected" indicator
        composeTestRule.onNodeWithContentDescription("Selected").assertDoesNotExist()

        // Click the row
        composeTestRule.onNodeWithText("1080p").performClick()
        composeTestRule.waitForIdle()
        assert(toggleCallCount == 1) { "onToggle should have been called once, was: $toggleCallCount" }
        assert(isSelected) { "isSelected should be true after toggle" }

        // Check icon with "Selected" contentDescription should be visible
        composeTestRule.onNodeWithContentDescription("Selected").assertIsDisplayed()
    }

    @Test
    fun listRowShowsValueAndChevron() {
        composeTestRule.setContent {
            UnchukoTheme {
                UListRow(
                    title = "Accent Color",
                    value = "Iris",
                    onClick = {}
                )
            }
        }

        // Value text should be visible
        composeTestRule.onNodeWithText("Iris").assertIsDisplayed()

        // Chevron with "Open" contentDescription should be visible
        composeTestRule.onNodeWithContentDescription("Open").assertIsDisplayed()
    }

    @Test
    fun tabBarMarksSelected() {
        composeTestRule.setContent {
            UnchukoTheme {
                UTabBar(
                    selected = Tab.Downloads,
                    onSelect = {}
                )
            }
        }

        // Find the Downloads tab node and check its semantics
        val downloadsNode = composeTestRule.onNodeWithText("Downloads")
        downloadsNode.assertIsDisplayed()

        // Check that it has Role.Tab and selected=true
        downloadsNode.fetchSemanticsNode().config.let { config ->
            assert(config[SemanticsProperties.Role] == Role.Tab) {
                "Downloads tab should have Role.Tab"
            }
            assert(config[SemanticsProperties.Selected] == true) {
                "Downloads tab should have selected=true"
            }
        }
    }

    @Test
    fun chipIsAButtonWithItsStateDescription() {
        composeTestRule.setContent {
            UnchukoTheme { UChip("Resume all", selected = false, onClick = {}, stateDescription = "All downloads paused") }
        }
        composeTestRule.onNodeWithText("Resume all")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "All downloads paused"))
    }

    @Test
    fun buttonIsAButtonWithItsClickLabel() {
        composeTestRule.setContent {
            UnchukoTheme { UButton("Copy", onClick = {}, onClickLabel = "Copy technical details") }
        }
        val node = composeTestRule.onNodeWithText("Copy")
        node.assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
        assertEquals("Copy technical details", node.fetchSemanticsNode().config.getOrNull(SemanticsActions.OnClick)?.label)
    }
}
