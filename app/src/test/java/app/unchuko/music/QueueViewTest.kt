package app.unchuko.music

import android.app.Application
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.assertCountEquals
import app.unchuko.data.entities.MediaKind
import app.unchuko.design.UnchukoTheme
import app.unchuko.library.libraryItem
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class QueueViewTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun aRepeatedIdDoesNotCrashTheQueuePanel() {
        val song = libraryItem(1, "youtube.com", kind = MediaKind.Audio, title = "Twice")
        compose.setContent { UnchukoTheme { QueueView(listOf(song, song), currentId = 1, onPick = {}) } }

        compose.onAllNodesWithText("Twice").assertCountEquals(2)
        assertNotEquals(queueEntryKey(0, 1), queueEntryKey(1, 1))
    }
}
