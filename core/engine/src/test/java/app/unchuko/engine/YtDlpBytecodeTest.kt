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

    /** `yt-dlp` is the launcher and its tree is complete: what a running fetch or download needs. */
    private fun assertRunnableLauncher(step: String) {
        val text = entry.readText()
        assertTrue("$step: launcher expected", text.contains(YtDlpBytecode.LAUNCHER_MARKER))
        val src = Regex("\"(src-[0-9a-f]+)\"").find(text)!!.groupValues[1]
        assertTrue("$step: tree complete", File(dir, "$src/yt_dlp/__init__.py").isFile)
        assertTrue("$step: tree complete", File(dir, "$src/yt_dlp/YoutubeDL.py").isFile)
    }

    private fun download(bytes: ByteArray) = File(dir, "yt-dlp.download.tmp").apply { writeBytes(bytes) }

    @Test
    fun installNeverLeavesAZipappThatIsAboutToBeReplaced() {
        val v1 = zipapp("1")
        entry.writeBytes(v1)
        val old = prepare() as Outcome.Launcher
        val v2 = zipapp("2")
        val steps = mutableListOf<String>()
        val bytecode = YtDlpBytecode(
            dir,
            freeBytes = { assertRunnableLauncher("space check"); Long.MAX_VALUE },
            checkpoint = {
                steps += it
                assertRunnableLauncher(it)
                // The new zip is kept only after the launcher swap: never a new zip beside the old launcher.
                assertArrayEquals(it, v1, zip.readBytes())
            },
        )

        val out = bytecode.install(download(v2)) as Outcome.Launcher

        assertEquals(listOf("extracted", "launcherSwapped"), steps)
        assertRunnableLauncher("after")
        assertTrue(entry.readText().contains("\"${out.srcDir.name}\""))
        assertEquals("__version__ = '2'\n", File(out.srcDir, "yt_dlp/__init__.py").readText())
        assertArrayEquals(v2, zip.readBytes())
        assertTrue(File(old.srcDir, "yt_dlp/__init__.py").isFile) // a running download may still use it
        assertFalse(File(dir, "yt-dlp.download.tmp").exists())
        assertTrue(leftovers().isEmpty())
    }

    @Test
    fun installThatCannotExtractSwitchesToTheNewZipappOnlyAtTheEnd() {
        entry.writeBytes(zipapp("1"))
        prepare()
        val v2 = zipapp("2")
        val bytecode = YtDlpBytecode(dir, freeBytes = { assertRunnableLauncher("space check"); 0L })

        val out = bytecode.install(download(v2))

        assertTrue(out is Outcome.ZipFallback)
        assertArrayEquals(v2, entry.readBytes())
        assertFalse(File(dir, "yt-dlp.download.tmp").exists())
    }

    @Test
    fun installOverTheBundledZipappSwapsInTheLauncher() {
        entry.writeBytes(zipapp("1"))
        val v2 = zipapp("2")

        val out = YtDlpBytecode(dir).install(download(v2)) as Outcome.Launcher

        assertRunnableLauncher("after")
        assertEquals("__version__ = '2'\n", File(out.srcDir, "yt_dlp/__init__.py").readText())
    }

    @Test
    fun installOfAnUnknownFileJustPutsItInPlace() {
        entry.writeBytes(zipapp("1"))

        prepare()
        assertTrue(zip.exists())

        assertTrue(YtDlpBytecode(dir).install(download("plain".toByteArray())) is Outcome.ZipFallback)
        assertEquals("plain", entry.readText())
        assertFalse(zip.exists()) // the older zip is not taken for this version later
        assertTrue(prepare() is Outcome.ZipFallback)
        assertEquals("plain", entry.readText())
    }

    @Test
    fun unrecognisedFileIsNotReplacedByALauncherForAnOlderZip() {
        entry.writeBytes(zipapp("1"))
        prepare()
        entry.writeText("something newer")

        assertTrue(prepare() is Outcome.ZipFallback)
        assertEquals("something newer", entry.readText())
    }

    @Test
    fun leftoverDownloadIsSweptAtInit() {
        entry.writeBytes(zipapp("1"))
        File(dir, "yt-dlp.download.tmp").writeText("half")

        prepare(deleteOld = true)

        assertFalse(File(dir, "yt-dlp.download.tmp").exists())
    }

    @Test
    fun launcherWithoutTreeOrZipIsRestoredFromTheBundledCopyInTheSameProcess() {
        val bundled = zipapp("bundled")
        entry.writeBytes(zipapp("1"))
        val first = prepare() as Outcome.Launcher
        first.srcDir.deleteRecursively()
        zip.delete()
        var restores = 0
        val bytecode = YtDlpBytecode(dir, restoreBundled = {
            restores++
            if (!entry.exists()) entry.writeBytes(bundled)
        })

        val out = bytecode.prepare(deleteOld = true) as Outcome.Launcher

        assertEquals(1, restores)
        assertRunnableLauncher("after")
        assertEquals("__version__ = 'bundled'\n", File(out.srcDir, "yt_dlp/__init__.py").readText())
        assertArrayEquals(bundled, zip.readBytes())
    }

    @Test
    fun lowSpaceIsNotRetriedOnEveryInitButIsOnceSpaceFrees() {
        entry.writeBytes(zipapp("1"))
        val need = entry.length() * YtDlpBytecode.SPACE_FACTOR
        assertTrue(prepare(free = need - 1) is Outcome.ZipFallback)
        zip.delete() // shows whether the next run copies the zipapp again

        val skipped = prepare(free = need - 1)

        assertTrue(skipped is Outcome.ZipFallback)
        assertTrue((skipped as Outcome.ZipFallback).reason.contains("not retrying"))
        assertFalse(zip.exists())
        assertTrue(prepare(free = need) is Outcome.Launcher)
        assertFalse(File(dir, YtDlpBytecode.FAILED_MARKER).exists())
    }

    @Test
    fun brokenZipappIsNotRetriedUntilANewOneArrives() {
        val app = zipapp("1", withPackage = false)
        entry.writeBytes(app)
        assertTrue(prepare() is Outcome.ZipFallback)
        zip.delete()

        assertTrue(prepare() is Outcome.ZipFallback)
        assertFalse(zip.exists())

        entry.writeBytes(zipapp("2"))
        assertTrue(prepare() is Outcome.Launcher)
    }

    @Test
    fun oldTreesAreRenamedAwayBeforeDeletion() {
        entry.writeBytes(zipapp("1"))
        val old = prepare() as Outcome.Launcher
        entry.writeBytes(zipapp("2"))
        prepare(deleteOld = false)
        // An interrupted delete from an earlier run: a renamed, half-deleted tree.
        File(dir, ".tmp-src-${old.srcDir.name}-1/yt_dlp").mkdirs()

        prepare(deleteOld = true)

        assertFalse(old.srcDir.exists())
        assertTrue(leftovers().isEmpty())
        assertEquals(1, srcDirs().size)
    }
}
