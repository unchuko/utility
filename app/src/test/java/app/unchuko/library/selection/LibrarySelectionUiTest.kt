package app.unchuko.library.selection

import android.app.Application
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import app.unchuko.data.entities.MediaKind
import app.unchuko.design.UnchukoTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class LibrarySelectionUiTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun topBarCountSelectAllAndCancel() {
        val calls = mutableListOf<String>()
        var all by mutableStateOf(false)
        compose.setContent {
            UnchukoTheme {
                LibrarySelectionTopBar(
                    count = 3,
                    allSelected = all,
                    onSelectAll = { calls += "all" },
                    onClear = { calls += "clear" },
                )
            }
        }

        compose.onNodeWithText("3 selected").assertIsDisplayed()
        compose.onNodeWithText("Select all").performClick()
        compose.onNodeWithText("Cancel").performClick()
        all = true
        compose.onNodeWithText("Deselect all").performClick()

        assertEquals(listOf("all", "clear", "clear"), calls)
    }

    @Test
    fun actionBarRunsEachActionAndDisablesWhileBusy() {
        val calls = mutableListOf<String>()
        var enabled by mutableStateOf(true)
        compose.setContent {
            UnchukoTheme {
                LibrarySelectionActionBar(
                    onPlay = { calls += "play" },
                    onQueue = { calls += "queue" },
                    onHide = { calls += "hide" },
                    onDelete = { calls += "delete" },
                    enabled = enabled,
                )
            }
        }

        listOf("Play", "Add to queue", "Hide", "Delete").forEach { compose.onNodeWithText(it).performClick() }
        assertEquals(listOf("play", "queue", "hide", "delete"), calls)

        enabled = false
        compose.onNodeWithText("Delete").assertIsNotEnabled()
        compose.onNodeWithText("Play").performClick()
        assertEquals(4, calls.size)
    }

    @Test
    fun moreShowsOnlyWhenGiven() {
        var more by mutableStateOf<(() -> Unit)?>(null)
        var opened = 0
        compose.setContent {
            UnchukoTheme {
                LibrarySelectionActionBar(onPlay = {}, onQueue = {}, onHide = {}, onDelete = {}, enabled = true, onMore = more)
            }
        }

        compose.onNodeWithText("More").assertDoesNotExist()
        more = { opened++ }
        compose.onNodeWithText("More").performClick()
        assertEquals(1, opened)
    }

    @Test
    fun bulkDeleteDialogConfirmsOnce() {
        val calls = mutableListOf<String>()
        compose.setContent {
            UnchukoTheme {
                BulkDeleteConfirmDialog(
                    count = 5,
                    kind = MediaKind.Video,
                    onCancel = { calls += "cancel" },
                    onDelete = { calls += "delete" },
                )
            }
        }

        compose.onNodeWithText("Delete 5 videos?").assertIsDisplayed()
        compose.onNodeWithText("This removes the files from your phone.").assertIsDisplayed()
        compose.onNodeWithText("Delete").performClick()
        assertEquals(listOf("delete"), calls)
    }

    @Test
    fun backClearsOnlyWhileEnabled() {
        var cleared = 0
        var enabled by mutableStateOf(true)
        lateinit var dispatcher: OnBackPressedDispatcher
        compose.setContent {
            dispatcher = LocalOnBackPressedDispatcherOwner.current!!.onBackPressedDispatcher
            SelectionBackHandler(enabled = enabled) { cleared++ }
        }

        compose.runOnIdle { dispatcher.onBackPressed() }
        assertEquals(1, cleared)

        enabled = false
        compose.runOnIdle { assertEquals(false, dispatcher.hasEnabledCallbacks()) }
    }
}
