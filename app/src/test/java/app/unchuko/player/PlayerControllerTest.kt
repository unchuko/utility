package app.unchuko.player

import app.unchuko.data.entities.MediaKind
import app.unchuko.library.FakeLibraryDao
import app.unchuko.library.libraryItem
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.Assert.assertEquals
import kotlin.test.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlayerControllerTest {
    /** Never completes the connection, like a MediaController still binding to the service. */
    private class PendingConnector : PlayerConnector {
        var connectCalls = 0
        override fun connect(onResult: (PlayerConnection?) -> Unit) {
            connectCalls++
        }
    }

    @Test
    fun nowPlayingSetBeforeControllerConnects() {
        val connector = PendingConnector()
        val controller = PlayerController(FakeLibraryDao(), connector, TestScope(UnconfinedTestDispatcher()))
        val song = libraryItem(3, "youtube.com", kind = MediaKind.Audio, title = "Midnight City")

        controller.play(song)

        val now = assertNotNull(controller.nowPlaying.value)
        assertEquals(song, now.item)
        assertTrue(now.isPlaying)
        assertEquals(listOf(song), controller.queue.value)
        assertEquals(1, connector.connectCalls)
    }

    @Test
    fun addToQueueNeedsSomethingLoadedThenAppends() {
        val controller = PlayerController(FakeLibraryDao(), PendingConnector(), TestScope(UnconfinedTestDispatcher()))
        val a = libraryItem(1, "youtube.com", kind = MediaKind.Audio)
        val b = libraryItem(2, "youtube.com", kind = MediaKind.Audio)
        val c = libraryItem(3, "youtube.com", kind = MediaKind.Audio)

        assertEquals(false, controller.addToQueue(listOf(b)))
        assertEquals(emptyList<Any>(), controller.queue.value)

        controller.play(a)
        assertTrue(controller.addToQueue(listOf(b, c)))
        assertEquals(listOf(a, b, c), controller.queue.value)
        assertEquals(a, controller.nowPlaying.value?.item) // playback not interrupted
    }
}
