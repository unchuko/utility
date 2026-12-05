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

        assertEquals(QueueAddResult.NothingLoaded, controller.addToQueue(listOf(b)))
        assertEquals(emptyList<Any>(), controller.queue.value)

        controller.play(a)
        assertEquals(QueueAddResult.Added(2), controller.addToQueue(listOf(b, c)))
        assertEquals(listOf(a, b, c), controller.queue.value)
        assertEquals(a, controller.nowPlaying.value?.item) // playback not interrupted
    }

    @Test
    fun addToQueueSkipsQueuedIdsAndNeverMixesKinds() {
        val controller = PlayerController(FakeLibraryDao(), PendingConnector(), TestScope(UnconfinedTestDispatcher()))
        val a = libraryItem(1, "youtube.com", kind = MediaKind.Audio)
        val b = libraryItem(2, "youtube.com", kind = MediaKind.Audio)
        val c = libraryItem(3, "youtube.com", kind = MediaKind.Audio)
        val video = libraryItem(4, "youtube.com")
        controller.play(a, queue = listOf(a, b))

        assertEquals(QueueAddResult.Added(1), controller.addToQueue(listOf(b, c, a)))
        assertEquals(listOf(1L, 2L, 3L), controller.queue.value.map { it.id }) // each id once
        assertEquals(QueueAddResult.AlreadyQueued, controller.addToQueue(listOf(a, c)))
        assertEquals(QueueAddResult.MixedKinds, controller.addToQueue(listOf(video)))
        assertEquals(3, controller.queue.value.size)
    }

    @Test
    fun removeFromQueueTakesHiddenTitlesOutOfTheState() {
        val controller = PlayerController(FakeLibraryDao(), PendingConnector(), TestScope(UnconfinedTestDispatcher()))
        val secret = libraryItem(1, "youtube.com", kind = MediaKind.Audio, title = "Secret")
        val other = libraryItem(2, "youtube.com", kind = MediaKind.Audio, title = "Other")
        controller.play(secret, queue = listOf(secret, other))

        controller.removeFromQueue(setOf(1))
        assertEquals(listOf("Other"), controller.queue.value.map { it.title })
        assertEquals("Other", controller.nowPlaying.value?.item?.title)

        controller.removeFromQueue(setOf(2)) // nothing left: stops
        assertEquals(emptyList<Any>(), controller.queue.value)
        assertEquals(null, controller.nowPlaying.value)
    }
}
