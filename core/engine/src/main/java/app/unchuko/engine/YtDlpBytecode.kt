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
 * Invariant: `yt-dlp` is runnable at every moment, and a zipapp at `yt-dlp` is never replaced while it may be
 * running (zipimport reopens the archive by path for lazy imports). A new tree is extracted to a temp folder that
 * is renamed into place only when complete, and only then is `yt-dlp` replaced (atomically) by the launcher.
 * Folders are renamed to a temp name before deletion, so a half-deleted tree never looks complete.
 * - [install] (updater): the new zipapp goes to `yt-dlp.zip` and its tree is extracted while the old launcher
 *   keeps running; only if extraction fails does the new zipapp itself go to `yt-dlp`.
 * - [prepare] (engine init, before any yt-dlp run): a zipapp at `yt-dlp` (the library's bundled copy on first
 *   run, or an earlier fallback) is the source of truth; it is kept as `yt-dlp.zip` and switched to the launcher.
 * Any failure leaves (or restores) a zipapp at `yt-dlp`. A failed extraction is remembered, so a phone low on
 * space does not re-copy and re-hash the zipapp on every start; it is retried once the file or the space changes.
 *
 * youtubedl-android copies its bundled yt-dlp only when `yt-dlp` is missing, and reads the version from
 * preferences, so it never touches the launcher.
 *
 * Side effects of running from source, none of which the app uses: yt-dlp reports its install type as unknown
 * (source) rather than zip, so `-U` refuses to self-update (the app has its own updater), and the plugin search
 * path next to the executable moves from the zip's folder to the tree.
 */
class YtDlpBytecode(
    private val dir: File,
    private val freeBytes: (File) -> Long = { it.usableSpace },
    /** Re-copies the library's bundled zipapp to `yt-dlp` (youtubedl-android's `init_ytdlp`). */
    private val restoreBundled: () -> Unit = {},
    /** Test hook: called at each step of [install] that changes the folder. */
    private val checkpoint: (String) -> Unit = {},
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
    private val failedMarker get() = File(dir, FAILED_MARKER)

    /**
     * Makes `yt-dlp` the launcher for the current zipapp. [deleteOld] removes other `src-*` trees and leftovers
     * of interrupted runs: pass it only when no yt-dlp process can be running (engine init), since a running
     * process still imports modules lazily from its tree. Never throws.
     */
    fun prepare(deleteOld: Boolean): Outcome = synchronized(LOCK) {
        try {
            prepareLocked(deleteOld, mayRestore = true)
        } catch (e: Exception) {
            fallback("${e.javaClass.simpleName}: ${e.message}")
        }
    }

    /**
     * Installs a verified, downloaded zipapp [newZipapp] (a file inside [dir]), which is moved away. While the
     * new tree is extracted, `yt-dlp` stays whatever ran before; it is replaced atomically by the new launcher,
     * or by the new zipapp if extraction fails. Old trees are kept until the next [prepare] with deleteOld.
     * Throws [IOException] only if the new version could not be installed at all.
     */
    fun install(newZipapp: File): Outcome = synchronized(LOCK) {
        if (kindOf(newZipapp) != Kind.ZIPAPP) {
            moveReplacing(newZipapp, entry)
            zip.delete() // an older zip must not be taken for this version later
            return Outcome.ZipFallback("Not a zipapp")
        }
        var failure: Failure? = null
        try {
            val key = sha256(newZipapp).take(KEY_LENGTH)
            val src = File(dir, SRC_PREFIX + key)
            failure = if (isCompleteTree(src)) null else {
                discard(src)
                extract(newZipapp, key, src)?.also { it.hash = key }
            }
            if (failure == null) {
                checkpoint("extracted")
                writeLauncherIfChanged(src.name)
                checkpoint("launcherSwapped")
                // Only after the swap: a crash before it leaves the old zip beside the old launcher. A failure
                // here leaves the new launcher with the old zip, which still runs; the download is swept at init.
                runCatching { moveReplacing(newZipapp, zip) }
                failedMarker.delete()
                return Outcome.Launcher(src)
            }
        } catch (e: Exception) {
            failure = Failure("${e.javaClass.simpleName}: ${e.message}")
        }
        // Only now, and atomically, does the new zipapp itself become what runs.
        if (newZipapp.isFile) moveReplacing(newZipapp, entry) else copyAtomically(zip, entry)
        val failed = failure ?: Failure("Unknown")
        remember(failed)
        Outcome.ZipFallback(failed.reason)
    }

    private fun prepareLocked(deleteOld: Boolean, mayRestore: Boolean): Outcome {
        if (deleteOld) deleteLeftovers()
        val kind = kindOf(entry)
        if (kind == Kind.LAUNCHER) {
            // Steady state: the launcher's tree is only ever renamed in complete, so no need to hash the zip.
            val current = launcherSrc(entry)?.let { File(dir, it) }
            if (current != null && isCompleteTree(current)) return finish(current, deleteOld)
        }
        when (kind) {
            Kind.ZIPAPP -> {
                skipReason()?.let { return Outcome.ZipFallback(it) }
                try {
                    copyAtomically(entry, zip)
                } catch (e: IOException) {
                    return Outcome.ZipFallback("Could not keep the zip: ${e.message}")
                }
            }
            // Neither ours nor a zipapp, and maybe newer than any zip kept: leave it alone.
            Kind.OTHER -> return Outcome.ZipFallback("Unrecognised yt-dlp left alone")
            else -> if (kindOf(zip) != Kind.ZIPAPP) {
                // A launcher without its tree or zip cannot run: restore the bundled copy and start over.
                if (kind == Kind.LAUNCHER) entry.delete()
                if (!mayRestore) return Outcome.NoYtDlp
                runCatching { restoreBundled() }
                return if (kindOf(entry) == Kind.MISSING) Outcome.NoYtDlp else prepareLocked(deleteOld, false)
            }
        }

        val key = sha256(zip).take(KEY_LENGTH)
        val src = File(dir, SRC_PREFIX + key)
        if (!isCompleteTree(src)) {
            discard(src)
            extract(zip, key, src)?.let {
                it.hash = key
                return fallback(it.reason).also { _ -> remember(it) }
            }
        }
        writeLauncherIfChanged(src.name)
        failedMarker.delete()
        return finish(src, deleteOld)
    }

    private fun finish(src: File, deleteOld: Boolean): Outcome {
        if (deleteOld) {
            dir.listFiles()?.filter { it.isDirectory && it.name.startsWith(SRC_PREFIX) && it.name != src.name }
                ?.forEach { discard(it) }
        }
        return Outcome.Launcher(src)
    }

    private fun launcherSrc(file: File): String? =
        Regex("\"($SRC_PREFIX[0-9a-f]+)\"").find(file.readText())?.groupValues?.get(1)

    private class Failure(val reason: String, val need: Long = 0, var hash: String = "")

    /** Extracts [source] into [target] through a temp folder. Returns the failure, or null on success. */
    private fun extract(source: File, key: String, target: File): Failure? {
        val need = source.length() * SPACE_FACTOR
        val free = freeBytes(dir)
        if (free < need) return Failure("Not enough space to extract yt-dlp ($free < $need bytes)", need)
        val tmp = File(dir, "$TMP_SRC_PREFIX$key-${System.nanoTime()}")
        return try {
            unzip(source, tmp)
            if (!isCompleteTree(tmp)) throw IOException("yt_dlp package missing from the zip")
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
            null
        } catch (e: Exception) {
            tmp.deleteRecursively()
            Failure("Extraction failed: ${e.message}")
        }
    }

    /**
     * Records a failed extraction of the zipapp now at `yt-dlp`: its size, time and hash, and the space it
     * needed if space was the problem.
     */
    private fun remember(failure: Failure) {
        runCatching {
            val e = entry
            failedMarker.writeText("${e.length()} ${e.lastModified()} ${failure.hash} ${failure.need}\n")
        }
    }

    /** Why [prepare] should not try the zipapp at `yt-dlp` again, or null to try. */
    private fun skipReason(): String? {
        val parts = runCatching { failedMarker.readText().trim().split(" ") }.getOrNull() ?: return null
        if (parts.size != 4) return null
        val sameFile = parts[0] == entry.length().toString() && parts[1] == entry.lastModified().toString()
        if (!sameFile) return null
        val need = parts[3].toLongOrNull() ?: return null
        if (need > 0 && freeBytes(dir) >= need) return null
        return "Extraction failed before for this version (${parts[2]}); not retrying" +
            if (need > 0) " until $need bytes are free" else ""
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

    /** Renames [folder] to a temp name, then deletes it: an interrupted delete is a leftover, not a tree. */
    private fun discard(folder: File) {
        if (!folder.exists()) return
        val doomed = File(dir, "$TMP_SRC_PREFIX${folder.name}-${System.nanoTime()}")
        (if (folder.renameTo(doomed)) doomed else folder).deleteRecursively()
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
            if (it.name.startsWith(TMP_SRC_PREFIX) || it.name.endsWith(PART) || it.name == DOWNLOAD_TMP) it.deleteRecursively()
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
        internal const val TMP_SRC_PREFIX = ".tmp-src-"
        internal const val FAILED_MARKER = ".extract-failed"
        private const val PART = ".part"
        /** YtDlpUpdater's download, left behind if the app died mid-update. */
        internal const val DOWNLOAD_TMP = "yt-dlp.download.tmp"
        private const val KEY_LENGTH = 16
        /** Source about 3.3x the zip, plus `__pycache__` about as much again, plus headroom. */
        internal const val SPACE_FACTOR = 8L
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
