package app.unchuko.engine

import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.zip.ZipInputStream

/**
 * Runs yt-dlp from an extracted copy of its zipapp, so Python caches bytecode (`__pycache__`) between runs
 * instead of compiling about 10 MB of source from the zip on every fetch and download.
 *
 * Layout in [dir] (youtubedl-android's `yt-dlp` folder):
 * - `yt-dlp`: what youtubedl-android runs (`libpython.so yt-dlp <args>`). Either the upstream zipapp or our launcher.
 * - `yt-dlp.zip`: the zipapp, kept.
 * - `src-<sha256>/`: the extracted zipapp, named by the zip's hash, so an update never reuses a stale tree.
 *
 * Invariant: `yt-dlp` is runnable at every moment. A zipapp at `yt-dlp` (the library's bundled copy on first
 * run, a fresh update, or an earlier fallback) is the source of truth: it is copied to `yt-dlp.zip`, extracted to
 * a temp folder that is renamed into place only when complete, and only then is `yt-dlp` replaced (atomically)
 * by the launcher. Any failure leaves (or restores) the zipapp at `yt-dlp`. youtubedl-android copies its bundled
 * yt-dlp only when `yt-dlp` is missing, and reads the version from preferences, so it never touches the launcher.
 */
class YtDlpBytecode(
    private val dir: File,
    private val freeBytes: (File) -> Long = { it.usableSpace },
) {
    sealed interface Outcome {
        /** `yt-dlp` is the launcher; Python imports from [srcDir]. */
        data class Launcher(val srcDir: File) : Outcome
        /** `yt-dlp` is (still) the zipapp; it works, just without cached bytecode. */
        data class ZipFallback(val reason: String) : Outcome
        /** Nothing to run from yet (youtubedl-android has not copied yt-dlp). */
        data object NoYtDlp : Outcome
    }

    private val entry get() = File(dir, ENTRY)
    private val zip get() = File(dir, ZIP)

    /**
     * Makes `yt-dlp` the launcher for the current zipapp. [deleteOld] removes other `src-*` trees and leftovers
     * of interrupted runs: pass it only when no yt-dlp process can be running (engine init), since a running
     * process still imports modules lazily from its tree. Never throws.
     */
    fun prepare(deleteOld: Boolean): Outcome = synchronized(LOCK) {
        try {
            prepareLocked(deleteOld)
        } catch (e: Exception) {
            fallback("${e.javaClass.simpleName}: ${e.message}")
        }
    }

    private fun prepareLocked(deleteOld: Boolean): Outcome {
        if (deleteOld) deleteLeftovers()
        val kind = kindOf(entry)
        if (kind == Kind.LAUNCHER) {
            // Steady state: the launcher's tree is only ever renamed in complete, so no need to hash the zip.
            val current = launcherSrc(entry)?.let { File(dir, it) }
            if (current != null && isCompleteTree(current)) return finish(current, deleteOld)
        }
        when (kind) {
            Kind.ZIPAPP -> try {
                copyAtomically(entry, zip)
            } catch (e: IOException) {
                return Outcome.ZipFallback("Could not keep the zip: ${e.message}")
            }
            else -> if (kindOf(zip) != Kind.ZIPAPP) {
                // A launcher without its tree or zip cannot run: let youtubedl-android restore its bundled copy.
                if (kind == Kind.LAUNCHER) entry.delete()
                return if (kind == Kind.OTHER) Outcome.ZipFallback("No zip kept") else Outcome.NoYtDlp
            }
        }

        val key = sha256(zip).take(KEY_LENGTH)
        val src = File(dir, SRC_PREFIX + key)
        if (!isCompleteTree(src)) {
            src.deleteRecursively()
            extract(key, src)?.let { return fallback(it) }
        }
        writeLauncherIfChanged(src.name)
        return finish(src, deleteOld)
    }

    private fun finish(src: File, deleteOld: Boolean): Outcome {
        if (deleteOld) {
            dir.listFiles()?.filter { it.isDirectory && it.name.startsWith(SRC_PREFIX) && it.name != src.name }
                ?.forEach { it.deleteRecursively() }
        }
        return Outcome.Launcher(src)
    }

    private fun launcherSrc(file: File): String? =
        Regex("\"($SRC_PREFIX[0-9a-f]+)\"").find(file.readText())?.groupValues?.get(1)

    /** Extracts [zip] into [target] through a temp folder. Returns an error, or null on success. */
    private fun extract(key: String, target: File): String? {
        val need = zip.length() * SPACE_FACTOR
        val free = freeBytes(dir)
        if (free < need) return "Not enough space to extract yt-dlp ($free < $need bytes)"
        val tmp = File(dir, "$TMP_SRC_PREFIX$key-${System.nanoTime()}")
        return try {
            unzip(zip, tmp)
            if (!isCompleteTree(tmp)) throw IOException("yt_dlp package missing from the zip")
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
            null
        } catch (e: Exception) {
            tmp.deleteRecursively()
            "Extraction failed: ${e.message}"
        }
    }

    private fun unzip(zipapp: File, into: File) {
        if (!into.mkdirs()) throw IOException("Could not create ${into.name}")
        val root = into.canonicalFile
        val offset = zipStart(zipapp)
        if (offset < 0) throw IOException("Not a zipapp")
        FileInputStream(zipapp).use { raw ->
            skipFully(raw, offset.toLong())
            ZipInputStream(BufferedInputStream(raw)).use { zin ->
                while (true) {
                    val e = zin.nextEntry ?: break
                    val out = File(root, e.name).canonicalFile
                    if (!out.path.startsWith(root.path + File.separator)) throw IOException("Bad entry ${e.name}")
                    if (e.isDirectory) {
                        out.mkdirs()
                    } else {
                        out.parentFile?.mkdirs()
                        FileOutputStream(out).use { zin.copyTo(it) }
                    }
                }
            }
        }
    }

    /** Restores the zipapp at `yt-dlp` if a launcher is there, so yt-dlp keeps working without the tree. */
    private fun fallback(reason: String): Outcome {
        runCatching {
            if (kindOf(entry) != Kind.ZIPAPP && kindOf(zip) == Kind.ZIPAPP) copyAtomically(zip, entry)
        }
        return Outcome.ZipFallback(reason)
    }

    private fun writeLauncherIfChanged(srcName: String) {
        val text = launcherScript(srcName)
        if (entry.isFile && entry.length() == text.length.toLong() && entry.readText() == text) return
        val part = File(dir, "$ENTRY$PART")
        FileOutputStream(part).use { out ->
            out.write(text.toByteArray())
            out.fd.sync()
        }
        moveReplacing(part, entry)
    }

    private fun copyAtomically(from: File, to: File) {
        val part = File(dir, to.name + PART)
        FileInputStream(from).use { input ->
            FileOutputStream(part).use { out ->
                input.copyTo(out)
                out.fd.sync()
            }
        }
        moveReplacing(part, to)
    }

    private fun moveReplacing(from: File, to: File) {
        try {
            Files.move(from.toPath(), to.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (e: IOException) {
            from.delete()
            throw e
        }
    }

    private fun deleteLeftovers() {
        dir.listFiles()?.forEach {
            if (it.name.startsWith(TMP_SRC_PREFIX) || it.name.endsWith(PART)) it.deleteRecursively()
        }
    }

    private enum class Kind { ZIPAPP, LAUNCHER, MISSING, OTHER }

    private fun kindOf(file: File): Kind {
        if (!file.isFile) return Kind.MISSING
        val head = ByteArray(HEAD_BYTES)
        val n = FileInputStream(file).use { readUpTo(it, head) }
        val start = String(head, 0, minOf(n, LAUNCHER_MARKER.length + 64), Charsets.ISO_8859_1)
        return when {
            start.contains(LAUNCHER_MARKER) -> Kind.LAUNCHER
            indexOfZipHeader(head, n) >= 0 -> Kind.ZIPAPP
            else -> Kind.OTHER
        }
    }

    private fun zipStart(file: File): Int {
        val head = ByteArray(HEAD_BYTES)
        val n = FileInputStream(file).use { readUpTo(it, head) }
        return indexOfZipHeader(head, n)
    }

    companion object {
        const val ENTRY = "yt-dlp"
        const val ZIP = "yt-dlp.zip"
        const val SRC_PREFIX = "src-"
        private const val TMP_SRC_PREFIX = ".tmp-src-"
        private const val PART = ".part"
        private const val KEY_LENGTH = 16
        /** Source about 3.3x the zip, plus `__pycache__` about as much again, plus headroom. */
        private const val SPACE_FACTOR = 8L
        /** A zipapp is `#!...python3\n` then the zip; a plain zip starts with the header. */
        private const val HEAD_BYTES = 1024
        internal const val LAUNCHER_MARKER = "# unchuko yt-dlp launcher"
        private val LOCK = Any()

        internal fun launcherScript(srcName: String) = """
            |#!/usr/bin/env python3
            |$LAUNCHER_MARKER: imports yt-dlp from an extracted tree so Python caches bytecode.
            |import os, sys
            |sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), "$srcName"))
            |import yt_dlp
            |yt_dlp.main()
            |""".trimMargin()

        private fun isCompleteTree(src: File) =
            File(src, "yt_dlp/__init__.py").isFile && File(src, "yt_dlp/YoutubeDL.py").isFile

        private fun indexOfZipHeader(buf: ByteArray, n: Int): Int {
            // Only at the very start (plain zip) or right after a "#!" line (zipapp).
            if (n >= 4 && isZipHeader(buf, 0)) return 0
            if (n < 2 || buf[0] != '#'.code.toByte() || buf[1] != '!'.code.toByte()) return -1
            val nl = (0 until n).firstOrNull { buf[it] == '\n'.code.toByte() } ?: return -1
            return if (nl + 4 < n && isZipHeader(buf, nl + 1)) nl + 1 else -1
        }

        private fun isZipHeader(b: ByteArray, i: Int) =
            b[i] == 0x50.toByte() && b[i + 1] == 0x4B.toByte() && b[i + 2] == 0x03.toByte() && b[i + 3] == 0x04.toByte()

        private fun readUpTo(input: InputStream, buf: ByteArray): Int {
            var total = 0
            while (total < buf.size) {
                val r = input.read(buf, total, buf.size - total)
                if (r < 0) break
                total += r
            }
            return total
        }

        private fun skipFully(input: InputStream, count: Long) {
            var left = count
            while (left > 0) {
                val s = input.skip(left)
                if (s <= 0) throw IOException("Unexpected end of zipapp")
                left -= s
            }
        }

        internal fun sha256(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            FileInputStream(file).use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val r = input.read(buffer)
                    if (r < 0) break
                    digest.update(buffer, 0, r)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
