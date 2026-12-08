package app.unchuko.login

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class WebViewCookieMarkerTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var dir: File
    private var wipes = 0

    /** A wipe that completes at once with [result]. */
    private fun wipe(result: Boolean = true): (onDone: (Boolean) -> Unit) -> Unit = { done ->
        wipes++
        done(result)
    }

    @Before fun setUp() {
        dir = tmp.newFolder("nobackup")
        WebViewCookieMarker.loginStartedInProcess = false
    }

    @After fun tearDown() {
        WebViewCookieMarker.loginStartedInProcess = false
    }

    private fun marker() = File(dir, "webview-login-used")

    /** Simulates a process that already ran one marker-based start (the legacy one-time wipe is done). */
    private fun adopt() {
        WebViewCookieMarker.wipeIfNeeded(dir, wipe())
        wipes = 0
    }

    /** A new process: the in-memory flag starts false. */
    private fun newProcess() {
        WebViewCookieMarker.loginStartedInProcess = false
    }

    @Test fun firstStartAfterUpgrade_wipesOnceEvenWithoutMarker() {
        assertTrue(WebViewCookieMarker.wipeIfNeeded(dir, wipe()))
        assertEquals(1, wipes)
        newProcess()
        assertFalse(WebViewCookieMarker.wipeIfNeeded(dir, wipe()))
        assertEquals(1, wipes)
    }

    @Test fun noMarker_noWipe() {
        adopt()
        assertFalse(WebViewCookieMarker.wipeIfNeeded(dir, wipe()))
        assertEquals(0, wipes)
    }

    @Test fun marker_wipesThenDeletesMarker() {
        adopt()
        WebViewCookieMarker.markUsed(dir)
        assertTrue(marker().exists())
        newProcess() // e.g. killed mid-login
        assertTrue(WebViewCookieMarker.wipeIfNeeded(dir, wipe()))
        assertEquals(1, wipes)
        assertFalse(marker().exists())
        // Nothing left to wipe on the start after that.
        newProcess()
        assertFalse(WebViewCookieMarker.wipeIfNeeded(dir, wipe()))
        assertEquals(1, wipes)
    }

    @Test fun markerIsDeletedOnlyAfterWipeCompletes() {
        adopt()
        WebViewCookieMarker.markUsed(dir)
        newProcess()
        var pending: ((Boolean) -> Unit)? = null
        WebViewCookieMarker.wipeIfNeeded(dir) { done -> pending = done }
        assertTrue(marker().exists())
        pending!!(true)
        assertFalse(marker().exists())
    }

    @Test fun failedWipe_keepsMarkerForNextStart() {
        adopt()
        WebViewCookieMarker.markUsed(dir)
        newProcess()
        WebViewCookieMarker.wipeIfNeeded(dir, wipe(result = false))
        assertTrue(marker().exists())
        newProcess()
        assertTrue(WebViewCookieMarker.wipeIfNeeded(dir, wipe()))
        assertFalse(marker().exists())
    }

    @Test fun throwingWipe_keepsMarker() {
        adopt()
        WebViewCookieMarker.markUsed(dir)
        newProcess()
        runCatching { WebViewCookieMarker.wipeIfNeeded(dir) { throw IllegalStateException("no provider") } }
        assertTrue(marker().exists())
    }

    @Test fun loginOpenInThisProcess_startupWipeLeavesMarker() {
        adopt()
        WebViewCookieMarker.markUsed(dir) // the login screen opened before the idle handler ran
        assertFalse(WebViewCookieMarker.wipeIfNeeded(dir, wipe()))
        assertEquals(0, wipes)
        assertTrue(marker().exists())
    }

    @Test fun loginOpenedWhileWipeRuns_keepsMarker() {
        adopt()
        WebViewCookieMarker.markUsed(dir)
        newProcess()
        var pending: ((Boolean) -> Unit)? = null
        WebViewCookieMarker.wipeIfNeeded(dir) { done -> pending = done }
        WebViewCookieMarker.markUsed(dir)
        pending!!(true)
        assertTrue(marker().exists())
    }

    @Test fun markUsed_throwsWhenMarkerCantBeWritten() {
        val notADir = tmp.newFile("plain-file")
        kotlin.test.assertFailsWith<java.io.IOException> { WebViewCookieMarker.markUsed(notADir) }
    }

    @Test fun markUsed_createsMissingDir() {
        val nested = File(dir, "missing")
        WebViewCookieMarker.markUsed(nested)
        assertTrue(File(nested, "webview-login-used").exists())
    }
}
