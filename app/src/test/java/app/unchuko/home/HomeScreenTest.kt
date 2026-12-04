package app.unchuko.home

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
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
}
