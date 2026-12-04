package app.unchuko.player

import android.app.Application
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.test.core.app.ApplicationProvider
import app.unchuko.download.SubtitleStore
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertSame

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class SubtitleItemsTest {
    private lateinit var subsDir: File
    private lateinit var store: SubtitleStore

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        subsDir = File(context.cacheDir, "subs-test").apply {
            deleteRecursively()
            mkdirs()
        }
        store = SubtitleStore(subsDir)
    }

    @After
    fun teardown() {
        subsDir.deleteRecursively()
    }

    @Test
    fun addsVttPerLanguage() {
        // Setup: create subtitle files for item ID 7
        File(subsDir, "7.en.vtt").writeText("WEBVTT\n")
        File(subsDir, "7.hi.vtt").writeText("WEBVTT\n")

        val item = MediaItem.Builder()
            .setMediaId("7")
            .setUri("content://media/external/video/7")
            .build()

        val result = withSubtitles(item, store)

        assertEquals(2, result.localConfiguration?.subtitleConfigurations?.size)

        val configs = result.localConfiguration?.subtitleConfigurations ?: error("No configs")
        val enConfig = configs.find { it.language == "en" } ?: error("Missing en config")
        val hiConfig = configs.find { it.language == "hi" } ?: error("Missing hi config")

        assertEquals("en", enConfig.id)
        assertEquals("en", enConfig.language)
        assertEquals(MimeTypes.TEXT_VTT, enConfig.mimeType)
        assertEquals("file://${File(subsDir, "7.en.vtt").canonicalPath}", enConfig.uri.toString())

        assertEquals("hi", hiConfig.id)
        assertEquals("hi", hiConfig.language)
        assertEquals(MimeTypes.TEXT_VTT, hiConfig.mimeType)
        assertEquals("file://${File(subsDir, "7.hi.vtt").canonicalPath}", hiConfig.uri.toString())
    }

    @Test
    fun vttConfigsNotDefault() {
        File(subsDir, "7.en.vtt").writeText("WEBVTT\n")

        val item = MediaItem.Builder()
            .setMediaId("7")
            .setUri("content://media/external/video/7")
            .build()

        val result = withSubtitles(item, store)

        val configs = result.localConfiguration?.subtitleConfigurations ?: error("No configs")
        configs.forEach { config ->
            assertEquals(0, config.selectionFlags, "selectionFlags should be 0 (not default)")
        }
    }

    @Test
    fun noSubsUnchanged() {
        // No subtitle files exist for ID 8
        val item = MediaItem.Builder()
            .setMediaId("8")
            .setUri("content://media/external/video/8")
            .build()

        val result = withSubtitles(item, store)

        assertSame(item, result, "Item without subs should return unchanged")
        assertEquals(0, result.localConfiguration?.subtitleConfigurations?.size ?: 0)
    }

    @Test
    fun nonNumericIdUnchanged() {
        File(subsDir, "7.en.vtt").writeText("WEBVTT\n")

        val item = MediaItem.Builder()
            .setMediaId("not-a-number")
            .setUri("content://media/external/video/7")
            .build()

        val result = withSubtitles(item, store)

        assertSame(item, result, "Item with non-numeric ID should return unchanged")
    }
}
