package app.unchuko.home

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.geometry.Offset
import app.unchuko.design.components.CollapsingTitleTags
import app.unchuko.design.UnchukoTheme
import app.unchuko.library.FakeLibraryDao
import app.unchuko.library.libraryItem
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class HomeScreenTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun homeShowsClipboardBanner() {
        val dao = FakeLibraryDao(listOf(libraryItem(1, "youtube.com", title = "Lo-fi beats")))
        val vm = HomeViewModel(dao, ClipboardWatcher(FakeClipboard("check https://www.youtube.com/watch?v=abc")))
        vm.checkClipboard()
        val opened = mutableListOf<String>()

        compose.setContent {
            UnchukoTheme {
                HomeScreen(vm, onOpenUrl = { opened += it }, onPlay = {}, onSeeAll = {}, readClipboard = { null })
            }
        }

        compose.onNodeWithText("Link copied from YouTube").assertIsDisplayed()
        compose.onNodeWithText("youtube.com/watch?v=abc").assertIsDisplayed()
        compose.onNodeWithText("Recently added").assertIsDisplayed()

        compose.onNodeWithText("Get").performClick()
        compose.waitForIdle()
        assertEquals(listOf("https://www.youtube.com/watch?v=abc"), opened)
        compose.onNodeWithText("Link copied from YouTube").assertDoesNotExist()
    }

    private fun showForRefresh(clipboard: FakeClipboard) {
        val dao = FakeLibraryDao(listOf(libraryItem(1, "youtube.com", title = "Lo-fi beats")))
        val vm = HomeViewModel(dao, ClipboardWatcher(clipboard))
        compose.setContent {
            UnchukoTheme {
                HomeScreen(vm, onOpenUrl = {}, onPlay = {}, onSeeAll = {}, readClipboard = { null })
            }
        }
        compose.waitForIdle()
    }

    /** A slow pull down from the middle of [tag]: past touch slop, then well past the refresh threshold. */
    private fun pullDown(tag: String) {
        compose.onNodeWithTag(tag).performTouchInput {
            down(center)
            repeat(30) {
                moveBy(Offset(0f, 20f))
                advanceEventTime(16)
            }
            up()
        }
        compose.mainClock.advanceTimeBy(2_000)
        compose.waitForIdle()
    }

    @Test
    fun pullingDownOnThePinnedSearchFieldRefreshes() {
        val clipboard = FakeClipboard()
        showForRefresh(clipboard)
        clipboard.text = "check https://www.youtube.com/watch?v=abc"
        compose.onNodeWithText("Link copied from YouTube").assertDoesNotExist()

        pullDown(CollapsingTitleTags.Pinned)

        compose.onNodeWithText("Link copied from YouTube").assertIsDisplayed()
    }

    @Test
    fun pullingDownOnTheBigTitleRefreshes() {
        val clipboard = FakeClipboard()
        showForRefresh(clipboard)
        clipboard.text = "check https://www.youtube.com/watch?v=abc"

        pullDown(CollapsingTitleTags.BigTitle)

        compose.onNodeWithText("Link copied from YouTube").assertIsDisplayed()
    }

    @Test
    fun tappingThePinnedSearchFieldDoesNotRefresh() {
        val clipboard = FakeClipboard()
        showForRefresh(clipboard)
        clipboard.text = "check https://www.youtube.com/watch?v=abc"

        compose.onNodeWithText("Paste a link or search your library").performClick()
        compose.mainClock.advanceTimeBy(2_000)
        compose.waitForIdle()

        compose.onNodeWithText("Link copied from YouTube").assertDoesNotExist()
    }
}
