package app.unchuko.engine

import app.unchuko.engine.YtDlpBytecode.Outcome
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class YtDlpBytecodeTest {
    @get:Rule val temp = TemporaryFolder()

    private lateinit var dir: File
    private val entry get() = File(dir, "yt-dlp")
    private val zip get() = File(dir, "yt-dlp.zip")
    private fun srcDirs() = dir.listFiles()!!.filter { it.isDirectory && it.name.startsWith("src-") }.map { it.name }.toSet()
    private fun leftovers() = dir.listFiles()!!.filter { it.name.startsWith(".tmp-src-") || it.name.endsWith(".part") }

    @Before fun setUp() {
        dir = temp.newFolder("yt-dlp")
    }

    private fun zipapp(version: String, vararg extra: Pair<String, String>, withPackage: Boolean = true): ByteArray {
        val bytes = ByteArrayOutputStream()
        bytes.write("#!/usr/bin/env python3\n".toByteArray())
        ZipOutputStream(bytes).use { z ->
            val files = buildList {
                add("__main__.py" to "import yt_dlp\n")
                if (withPackage) {
                    add("yt_dlp/__init__.py" to "__version__ = '$version'\n")
                    add("yt_dlp/YoutubeDL.py" to "# $version\n")
                    add("yt_dlp/extractor/common.py" to "# extractor\n")
                }
                addAll(extra)
            }
            for ((name, text) in files) {
                z.putNextEntry(ZipEntry(name))
                z.write(text.toByteArray())
                z.closeEntry()
            }
        }
        return bytes.toByteArray()
    }

    private fun prepare(deleteOld: Boolean = true, free: Long = Long.MAX_VALUE) =
        YtDlpBytecode(dir, freeBytes = { free }).prepare(deleteOld)

    @Test
    fun bundledZipappIsKeptExtractedAndReplacedByLauncher() {
        val app = zipapp("2026.01.01")
        entry.writeBytes(app)

        val out = prepare()

        assertTrue(out is Outcome.Launcher)
        val src = (out as Outcome.Launcher).srcDir
        assertTrue(src.name.startsWith("src-"))
        assertEquals("__version__ = '2026.01.01'\n", File(src, "yt_dlp/__init__.py").readText())
        assertTrue(File(src, "yt_dlp/extractor/common.py").isFile)
        assertArrayEquals(app, zip.readBytes())
        val launcher = entry.readText()
        assertTrue(launcher.contains(YtDlpBytecode.LAUNCHER_MARKER))
        assertTrue(launcher.contains("\"${src.name}\""))
        assertTrue(launcher.contains("yt_dlp.main()"))
        assertTrue(leftovers().isEmpty())
    }

    @Test
    fun secondRunLeavesEverythingAsIs() {
        entry.writeBytes(zipapp("1"))
        val first = prepare() as Outcome.Launcher
        val launcherBefore = entry.readText()
        entry.setLastModified(1_000_000L)

        val second = prepare()

        assertEquals(first, second)
        assertEquals(launcherBefore, entry.readText())
        assertEquals(1_000_000L, entry.lastModified())
        assertEquals(setOf(first.srcDir.name), srcDirs())
    }

    @Test
    fun updateReExtractsAndOldTreeGoesOnlyWhenAllowed() {
        entry.writeBytes(zipapp("1"))
        val old = prepare() as Outcome.Launcher

        // The updater installs the new zipapp at yt-dlp, then prepares without deleting (a download may run).
        val v2 = zipapp("2")
        entry.writeBytes(v2)
        val new = prepare(deleteOld = false) as Outcome.Launcher

        assertTrue(old.srcDir.name != new.srcDir.name)
        assertEquals("__version__ = '2'\n", File(new.srcDir, "yt_dlp/__init__.py").readText())
        assertArrayEquals(v2, zip.readBytes())
        assertTrue(entry.readText().contains(new.srcDir.name))
        assertEquals(setOf(old.srcDir.name, new.srcDir.name), srcDirs())

        // Next engine init cleans up.
        prepare(deleteOld = true)
        assertEquals(setOf(new.srcDir.name), srcDirs())
    }

    @Test
    fun lowSpaceKeepsTheZipapp() {
        val app = zipapp("1")
        entry.writeBytes(app)

        val out = prepare(free = 1024)

        assertTrue(out is Outcome.ZipFallback)
        assertArrayEquals(app, entry.readBytes())
        assertTrue(srcDirs().isEmpty())
        assertTrue(leftovers().isEmpty())
    }

    @Test
    fun zipWithoutPackageFallsBackAndLeavesNoTemp() {
        val app = zipapp("1", withPackage = false)
        entry.writeBytes(app)

        val out = prepare()

        assertTrue(out is Outcome.ZipFallback)
        assertArrayEquals(app, entry.readBytes())
        assertTrue(srcDirs().isEmpty())
        assertTrue(leftovers().isEmpty())
    }

    @Test
    fun corruptZipFallsBack() {
        val app = zipapp("1")
        val broken = app.copyOf(app.size / 2)
        entry.writeBytes(broken)

        val out = prepare()

        assertTrue(out is Outcome.ZipFallback)
        assertArrayEquals(broken, entry.readBytes())
        assertTrue(srcDirs().isEmpty())
        assertTrue(leftovers().isEmpty())
    }

    @Test
    fun entriesOutsideTheTreeAreRejected() {
        val app = zipapp("1", "../evil.py" to "x")
        entry.writeBytes(app)

        val out = prepare()

        assertTrue(out is Outcome.ZipFallback)
        assertFalse(File(dir, "evil.py").exists())
        assertFalse(File(dir.parentFile, "evil.py").exists())
        assertArrayEquals(app, entry.readBytes())
    }

    @Test
    fun missingTreeIsReExtractedFromTheKeptZip() {
        entry.writeBytes(zipapp("1"))
        val first = prepare() as Outcome.Launcher
        first.srcDir.deleteRecursively()

        val again = prepare()

        assertEquals(first, again)
        assertTrue(File(first.srcDir, "yt_dlp/__init__.py").isFile)
    }

    @Test
    fun missingTreeThatCannotBeExtractedRestoresTheZipapp() {
        val app = zipapp("1")
        entry.writeBytes(app)
        val first = prepare() as Outcome.Launcher
        first.srcDir.deleteRecursively()

        val out = prepare(free = 0)

        assertTrue(out is Outcome.ZipFallback)
        assertArrayEquals(app, entry.readBytes())
    }

    @Test
    fun fallbackIsRetriedOnTheNextInit() {
        val app = zipapp("1")
        entry.writeBytes(app)
        assertTrue(prepare(free = 0) is Outcome.ZipFallback)

        assertTrue(prepare() is Outcome.Launcher)
        assertArrayEquals(app, zip.readBytes())
    }

    @Test
    fun interruptedRunLeftoversAreRemoved() {
        entry.writeBytes(zipapp("1"))
        File(dir, ".tmp-src-abc-1").mkdirs()
        File(dir, ".tmp-src-abc-1/yt_dlp").mkdirs()
        File(dir, "yt-dlp.part").writeText("half")
        File(dir, "yt-dlp.zip.part").writeText("half")

        prepare()

        assertTrue(leftovers().isEmpty())
    }

    @Test
    fun launcherWithoutTreeOrZipIsRemovedSoTheLibraryRestoresIt() {
        entry.writeBytes(zipapp("1"))
        val first = prepare() as Outcome.Launcher
        first.srcDir.deleteRecursively()
        zip.delete()

        assertEquals(Outcome.NoYtDlp, prepare())
        assertFalse(entry.exists())
    }

    @Test
    fun nothingInstalledYet() {
        assertEquals(Outcome.NoYtDlp, prepare())
    }

    @Test
    fun unknownFileIsLeftAlone() {
        entry.writeText("not a zipapp")

        assertTrue(prepare() is Outcome.ZipFallback)
        assertEquals("not a zipapp", entry.readText())
        assertFalse(zip.exists())
    }
}
