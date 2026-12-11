package app.unchuko.design

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import app.unchuko.design.components.UButton
import app.unchuko.design.components.UButtonDefaults
import app.unchuko.design.components.UButtonLeadingIconTag
import app.unchuko.design.components.UButtonStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class UButtonTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun defaultButtonIsUnchanged() {
        assertEquals(Radius.md, UButtonDefaults.cornerRadius(pill = false))
        compose.setContent {
            UnchukoTheme {
                Column {
                    UButton("Download", onClick = {}, modifier = Modifier.testTag("b"))
                    // The UButton body before leading icons / pills / Glass, verbatim.
                    Box(
                        Modifier.testTag("ref")
                            .clip(RoundedCornerShape(Radius.md))
                            .background(UnchukoTheme.colors.accent)
                            .clickable(role = Role.Button) {}
                            .padding(horizontal = 24.dp, vertical = 15.dp),
                        contentAlignment = Alignment.Center,
                    ) { Text("Download", style = UnchukoTheme.type.headline, color = UnchukoTheme.colors.onAccent) }
                }
            }
        }
        compose.onAllNodesWithTag(UButtonLeadingIconTag, useUnmergedTree = true).assertCountEquals(0)
        val ref = compose.onNodeWithTag("ref").getUnclippedBoundsInRoot()
        compose.onNodeWithTag("b").assertHeightIsEqualTo(ref.height).assertWidthIsEqualTo(ref.width)
    }

    @Test
    fun pillUsesFullRadiusAndKeepsA48dpTarget() {
        assertEquals(Radius.full, UButtonDefaults.cornerRadius(pill = true))
        compose.setContent { UnchukoTheme { UButton("Go", onClick = {}, pill = true, modifier = Modifier.testTag("b")) } }
        compose.onNodeWithTag("b").assertHeightIsAtLeast(48.dp)
    }

    @Test
    fun leadingIconIsDecorativeAndMergedIntoTheButton() {
        compose.setContent {
            UnchukoTheme {
                UButton("Paste a link", onClick = {}, style = UButtonStyle.Tinted, leadingIcon = UIcons.Clipboard, pill = true)
            }
        }
        compose.onNodeWithTag(UButtonLeadingIconTag, useUnmergedTree = true).assertExists()
        compose.onAllNodes(hasClickAction()).assertCountEquals(1)
        val node = compose.onNodeWithText("Paste a link")
        node.assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
        val config = node.fetchSemanticsNode().config
        assertEquals(listOf("Paste a link"), config.getOrNull(SemanticsProperties.Text)?.map { it.text })
        assertNull(config.getOrNull(SemanticsProperties.ContentDescription))
    }

    @Test
    fun leadingIconSitsAfterTheTextInRtl() {
        compose.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                UnchukoTheme { UButton("Show video", onClick = {}, leadingIcon = UIcons.Film, pill = true) }
            }
        }
        val icon = compose.onNodeWithTag(UButtonLeadingIconTag, useUnmergedTree = true).getUnclippedBoundsInRoot()
        val text = compose.onNodeWithText("Show video", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue("icon on the right in RTL", icon.left >= text.right)
    }

    @Test
    fun atDoubleFontScaleTheIconGrowsAndTheTextWrapsInsideTheButton() {
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = 2f)) {
                UnchukoTheme {
                    Box(Modifier.width(220.dp)) {
                        UButton(
                            "Paste a link from anywhere",
                            onClick = {},
                            style = UButtonStyle.Tinted,
                            leadingIcon = UIcons.Clipboard,
                            pill = true,
                            modifier = Modifier.testTag("b"),
                        )
                    }
                }
            }
        }
        val button = compose.onNodeWithTag("b").getUnclippedBoundsInRoot()
        val icon = compose.onNodeWithTag(UButtonLeadingIconTag, useUnmergedTree = true).getUnclippedBoundsInRoot()
        val text = compose.onNodeWithText("Paste a link from anywhere", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue("icon scales with text", icon.width > 30.dp)
        assertTrue("button fits its box", button.width <= 220.dp)
        assertTrue("text wraps inside", text.right <= button.right && text.bottom <= button.bottom)
        assertTrue("text keeps its own room beside the icon", text.left >= icon.right)
    }

    @Test
    fun nonPillButtonHasNoPressScale() {
        assertEquals(1f, UButtonDefaults.pressScale(pressed = true, reduced = false, pill = false))
        assertEquals(1f, UButtonDefaults.pressAlpha(pressed = true, pill = false))
    }

    @Test
    fun pillButtonScalesOnPress() {
        assertEquals(UButtonDefaults.PressedScale, UButtonDefaults.pressScale(pressed = true, reduced = false, pill = true))
        assertEquals(UButtonDefaults.PressedAlpha, UButtonDefaults.pressAlpha(pressed = true, pill = true))
        assertEquals(1f, UButtonDefaults.pressScale(pressed = false, reduced = false, pill = true))
        assertEquals(1f, UButtonDefaults.pressAlpha(pressed = false, pill = true))
    }

    @Test
    fun reducedMotionKeepsThePillStillWhenPressed() {
        assertEquals(1f, UButtonDefaults.pressScale(pressed = true, reduced = true, pill = true))
    }

    @Test
    fun glassKeepsWhiteTextReadableOnLightAndDarkCovers() {
        val light = Color(0xFFF5E6C8) // cream cover
        val bright = Color(0xFFFFD60A) // saturated yellow
        val dark = Color(0xFF1E1030) // Now Playing floor
        val mid = Color(0xFF9D174D) // fallback mid stop
        for (backdrop in listOf(light, bright, dark, mid, Color.White, Color.Unspecified)) {
            assertTrue("$backdrop: ${UButtonDefaults.glassContrast(backdrop)}", UButtonDefaults.glassContrast(backdrop) >= 4.5)
        }
        // The smoke is only as dark as needed: a dark cover gets the lightest glass.
        assertEquals(UButtonDefaults.GlassMinScrim, UButtonDefaults.glassScrimAlpha(dark))
        assertTrue(UButtonDefaults.glassScrimAlpha(light) > UButtonDefaults.glassScrimAlpha(mid))
    }
}
