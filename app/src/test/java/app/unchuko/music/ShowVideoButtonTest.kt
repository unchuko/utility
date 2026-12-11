package app.unchuko.music

import android.app.Application
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import app.unchuko.data.entities.MediaKind
import app.unchuko.design.UnchukoTheme
import app.unchuko.library.libraryItem
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class ShowVideoButtonTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun videoItemShowsTheGlassPillAndOpensTheVideo() {
        val opened = mutableListOf<Long>()
        compose.setContent {
            UnchukoTheme {
                ShowVideoButton(libraryItem(7, "youtube.com", kind = MediaKind.Video), ArtworkTint.FALLBACK[1]) {
                    opened += it
                }
            }
        }
        compose.onNodeWithText("Show video")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
            .performClick()
        assertEquals(listOf(7L), opened)
    }

    @Test
    fun audioItemHasNoShowVideo() {
        compose.setContent {
            UnchukoTheme {
                ShowVideoButton(libraryItem(8, "youtube.com", kind = MediaKind.Audio), ArtworkTint.FALLBACK[1]) {}
            }
        }
        compose.onNodeWithText("Show video").assertDoesNotExist()
    }
}
