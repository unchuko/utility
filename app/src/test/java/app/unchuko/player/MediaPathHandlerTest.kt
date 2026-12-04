package app.unchuko.player

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.unchuko.data.entities.LibraryItem
import app.unchuko.library.libraryItem
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class MediaPathHandlerTest {
    private lateinit var context: Context
    private lateinit var hiddenDir: File
    private val items = mutableMapOf<Long, LibraryItem>()

    private fun handler() = MediaPathHandler(context.contentResolver, { items[it] }, hiddenDir, File(context.filesDir, "subs"))

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        hiddenDir = File(context.filesDir, "hidden").apply { mkdirs() }
        val file = File(hiddenDir, "clip.mp4").apply { writeBytes(ByteArray(1000) { it.toByte() }) }
        items[7] = libraryItem(7, "youtube.com").copy(contentUri = file.absolutePath, isHidden = true)
    }

    @Test
    fun rangeRequestReturns206() {
        val response = handler().handle("7", mapOf("Range" to "bytes=0-99"))!!
        assertEquals(206, response.statusCode)
        assertEquals("bytes 0-99/1000", response.responseHeaders["Content-Range"])
        assertEquals("100", response.responseHeaders["Content-Length"])
        assertEquals("video/mp4", response.mimeType)
        val body = response.data.use { it.readBytes() }
        assertEquals(100, body.size)
        assertEquals(99.toByte(), body.last())
    }

    @Test
    fun unknownIdReturns404() {
        assertEquals(404, handler().handle("99", emptyMap())!!.statusCode)
    }

    @Test
    fun hiddenPathOutsideHiddenDirRejected() {
        val secret = File(context.filesDir, "secret.bin").apply { writeBytes(ByteArray(10)) }
        items[8] = libraryItem(8, "youtube.com").copy(contentUri = secret.absolutePath, isHidden = true)
        items[9] = libraryItem(9, "youtube.com").copy(contentUri = File(hiddenDir, "../secret.bin").path, isHidden = true)
        assertEquals(404, handler().handle("8", emptyMap())!!.statusCode)
        assertEquals(404, handler().handle("9", emptyMap())!!.statusCode)
    }

    @Test
    fun nonZeroRangeSkipsCorrectly() {
        val response = handler().handle("7", mapOf("range" to "bytes=500-599"))!!
        assertEquals(206, response.statusCode)
        assertEquals("bytes 500-599/1000", response.responseHeaders["Content-Range"])
        val body = response.data.use { it.readBytes() }
        assertEquals(ByteArray(100) { (500 + it).toByte() }.toList(), body.toList())
    }

    @Test
    fun invalidRangeReturns416() {
        // Start digits present but overflow Long: must not be read as a suffix range.
        val response = handler().handle("7", mapOf("Range" to "bytes=99999999999999999999-100"))!!
        assertEquals(416, response.statusCode)
        assertEquals("bytes */1000", response.responseHeaders["Content-Range"])
    }

    @Test
    fun noRangeReturns200FullLength() {
        val response = handler().handle("7", emptyMap())!!
        assertEquals(200, response.statusCode)
        assertEquals("1000", response.responseHeaders["Content-Length"])
        assertEquals(1000, response.data.use { it.readBytes() }.size)
    }

    @Test
    fun multiRangeIsIgnoredWithFullBody() {
        val response = handler().handle("7", mapOf("Range" to "bytes=0-9,20-29"))!!
        assertEquals(200, response.statusCode)
        assertEquals(1000, response.data.use { it.readBytes() }.size)
    }
}
