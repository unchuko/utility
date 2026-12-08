package app.unchuko.engine

import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
class RestoreBundledYtDlpTest {
    @get:Rule val temp = TemporaryFolder()

    private fun bundledZipapp(): ByteArray {
        val bytes = ByteArrayOutputStream()
        bytes.write("#!/usr/bin/env python3\n".toByteArray())
        ZipOutputStream(bytes).use { z ->
            for (name in listOf("yt_dlp/__init__.py", "yt_dlp/YoutubeDL.py")) {
                z.putNextEntry(ZipEntry(name))
                z.write("# bundled\n".toByteArray())
                z.closeEntry()
            }
        }
        return bytes.toByteArray()
    }

    @Test
    fun restoringTheBundledCopyForgetsTheInstalledVersion() {
        val context = RuntimeEnvironment.getApplication()
        val prefs = context.getSharedPreferences("youtubedl-android", Context.MODE_PRIVATE)
        prefs.edit().putString("dlpVersion", "2026.12.01").putString("dlpVersionName", "yt-dlp 2026.12.01").commit()
        val dir = temp.newFolder("yt-dlp")
        // A launcher whose tree and zip are gone.
        File(dir, "yt-dlp").writeText(YtDlpBytecode.launcherScript("src-0123456789abcdef"))
        var restored = 0
        val bytecode = YtDlpBytecode(dir, restoreBundled = {
            restoreBundledYtDlp(context) {
                restored++
                File(dir, "yt-dlp").writeBytes(bundledZipapp())
            }
        })

        val out = bytecode.prepare(deleteOld = true)

        assertEquals(1, restored)
        assertTrue(out is YtDlpBytecode.Outcome.Launcher)
        assertNull(prefs.getString("dlpVersion", null))
        assertNull(prefs.getString("dlpVersionName", null))
    }

    @Test
    fun versionIsKeptWhenNothingIsRestored() {
        val context = RuntimeEnvironment.getApplication()
        val prefs = context.getSharedPreferences("youtubedl-android", Context.MODE_PRIVATE)
        prefs.edit().putString("dlpVersion", "2026.12.01").commit()
        val dir = temp.newFolder("yt-dlp")
        File(dir, "yt-dlp").writeBytes(bundledZipapp())
        val bytecode = YtDlpBytecode(dir, restoreBundled = { restoreBundledYtDlp(context) {} })

        assertTrue(bytecode.prepare(deleteOld = true) is YtDlpBytecode.Outcome.Launcher)
        assertEquals("2026.12.01", prefs.getString("dlpVersion", null))
    }
}
