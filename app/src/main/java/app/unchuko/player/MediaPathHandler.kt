package app.unchuko.player

import android.content.ContentResolver
import android.content.res.AssetFileDescriptor
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import android.webkit.WebResourceResponse
import androidx.webkit.WebViewAssetLoader
import app.unchuko.data.entities.LibraryItem
import kotlinx.coroutines.runBlocking
import app.unchuko.download.SubtitleStore
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileNotFoundException
import java.io.FileInputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream

/**
 * Serves `https://appassets.androidplatform.net/media/<libraryItemId>` from the item's contentUri, with HTTP
 * Range support (206 + Content-Range) so `<video>` can seek.
 *
 * `WebViewAssetLoader.PathHandler.handle(path)` gets no request headers, so the WebView client calls
 * [handle] with `WebResourceRequest.requestHeaders` directly; the plain [handle] (no Range → 200) is kept for
 * the asset-loader contract.
 *
 * Sources: `content://` URIs (MediaStore items) and private file paths, but only paths whose canonical form is
 * inside [hiddenDir] (filesDir/hidden), so a tampered row cannot read arbitrary app files.
 */
class MediaPathHandler(
    private val resolver: ContentResolver,
    private val lookup: suspend (Long) -> LibraryItem?,
    private val hiddenDir: File,
    private val subsDir: File,
) : WebViewAssetLoader.PathHandler {

    override fun handle(path: String): WebResourceResponse? = handle(path, emptyMap())

    /**
     * [path] is relative to `/media/` (i.e. the item id). Called on the WebView's IO thread; never throws
     * (an exception here would crash the renderer callback): missing/unreadable → 404, I/O failure → 500.
     */
    fun handle(path: String, headers: Map<String, String>): WebResourceResponse? {
        val id = path.trim('/').toLongOrNull() ?: return notFound()
        var source: Source? = null
        return try {
            val item = runBlocking { lookup(id) } ?: return notFound()
            source = openSource(item) ?: return notFound()
            val range = headers.entries.firstOrNull { it.key.equals("Range", ignoreCase = true) }?.value
            respond(source, range)
        } catch (e: FileNotFoundException) {
            source?.close()
            notFound()
        } catch (e: SecurityException) {
            source?.close()
            notFound()
        } catch (e: IOException) {
            source?.close()
            status(500, "Internal Server Error")
        } catch (e: IllegalStateException) {
            source?.close()
            status(500, "Internal Server Error")
        } catch (e: IllegalArgumentException) {
            source?.close()
            notFound()
        }
    }

    /** `/subs/<id>/<lang>` → that item's VTT from [subsDir] only; [path] is relative to `/subs/`. */
    fun handleSubtitle(path: String): WebResourceResponse {
        val parts = path.trim('/').split('/')
        if (parts.size != 2) return notFound()
        val id = parts[0].toLongOrNull() ?: return notFound()
        return try {
            runBlocking { lookup(id) } ?: return notFound()
            val file = SubtitleStore(subsDir).file(id, parts[1]) ?: return notFound()
            WebResourceResponse(
                "text/vtt", "utf-8", 200, "OK",
                mapOf("Content-Length" to file.length().toString(), "Cache-Control" to "no-store"),
                FileInputStream(file),
            )
        } catch (e: IOException) {
            notFound()
        } catch (e: SecurityException) {
            notFound()
        } catch (e: IllegalStateException) {
            notFound()
        }
    }

    private fun respond(source: Source, rangeHeader: String?): WebResourceResponse {
        val total = source.length
        val common = mapOf("Accept-Ranges" to "bytes", "Cache-Control" to "no-store")
        val parsed = if (total > 0) RangeHeader.classify(rangeHeader, total) else RangeHeader.Result.Absent
        return when (parsed) {
            RangeHeader.Result.Absent, RangeHeader.Result.Ignored -> {
                val headers = if (total > 0) common + ("Content-Length" to total.toString()) else common
                WebResourceResponse(source.mime, null, 200, "OK", headers, source.open(0, total))
            }
            RangeHeader.Result.Invalid -> {
                source.close()
                WebResourceResponse(
                    "text/plain", null, 416, "Range Not Satisfiable",
                    common + ("Content-Range" to "bytes */$total"), ByteArrayInputStream(ByteArray(0)),
                )
            }
            is RangeHeader.Result.Valid -> {
                val range = parsed.range
                val length = range.last - range.first + 1
                WebResourceResponse(
                    source.mime, null, 206, "Partial Content",
                    common + mapOf(
                        "Content-Range" to "bytes ${range.first}-${range.last}/$total",
                        "Content-Length" to length.toString(),
                    ),
                    source.open(range.first, length),
                )
            }
        }
    }

    private fun openSource(item: LibraryItem): Source? {
        val uri = Uri.parse(item.contentUri)
        return when (uri.scheme) {
            ContentResolver.SCHEME_CONTENT -> openContent(uri)
            null, "file" -> safeHiddenFile(File(uri.path ?: item.contentUri))?.let { file ->
                Source(file.length(), mimeFor(file.extension)) { FileInputStream(file) }
            }
            else -> null
        }
    }

    private fun openContent(uri: Uri): Source? {
        val afd: AssetFileDescriptor = try {
            resolver.openAssetFileDescriptor(uri, "r")
        } catch (_: IOException) {
            null
        } catch (_: SecurityException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        } ?: return null
        var length = afd.length
        if (length == AssetFileDescriptor.UNKNOWN_LENGTH) length = querySize(uri) ?: -1
        val name = queryName(uri)
        val mime = resolver.getType(uri) ?: mimeFor(name?.substringAfterLast('.', "") ?: "")
        return Source(length, mime, onClose = { afd.close() }) { afd.createInputStream() }
    }

    private fun querySize(uri: Uri): Long? = try {
        resolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else null
        }
    } catch (_: RuntimeException) {
        null
    }

    private fun queryName(uri: Uri): String? = try {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    } catch (_: RuntimeException) {
        null
    }

    /** The canonical file if it is a regular file strictly inside [hiddenDir]; otherwise null. */
    private fun safeHiddenFile(file: File): File? = try {
        val root = hiddenDir.canonicalFile
        val canonical = file.canonicalFile
        canonical.takeIf { it.isFile && it.path.startsWith(root.path + File.separator) }
    } catch (_: IOException) {
        null
    }

    private class Source(
        val length: Long,
        val mime: String,
        private val onClose: () -> Unit = {},
        private val stream: () -> InputStream,
    ) {
        /** Stream of [count] bytes from [offset] ([count] ≤ 0 means to the end). */
        fun open(offset: Long, count: Long): InputStream {
            val input = stream()
            try {
                var toSkip = offset
                while (toSkip > 0) {
                    val skipped = input.skip(toSkip)
                    if (skipped <= 0) {
                        if (input.read() == -1) throw IOException("Range start past end of stream")
                        toSkip--
                    } else {
                        toSkip -= skipped
                    }
                }
            } catch (e: IOException) {
                input.close()
                onClose()
                throw e
            }
            return BoundedStream(input, if (count > 0) count else Long.MAX_VALUE, onClose)
        }

        fun close() = onClose()
    }

    private class BoundedStream(input: InputStream, private var remaining: Long, private val onClose: () -> Unit) :
        FilterInputStream(input) {
        override fun read(): Int {
            if (remaining <= 0) return -1
            val b = super.read()
            if (b >= 0) remaining--
            return b
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (remaining <= 0) return -1
            val n = super.read(b, off, minOf(len.toLong(), remaining).toInt())
            if (n > 0) remaining -= n
            return n
        }

        override fun available(): Int = minOf(super.available().toLong(), remaining).toInt()

        override fun close() {
            try {
                super.close()
            } finally {
                onClose()
            }
        }
    }

    companion object {
        /** MIME type by file extension; WebView needs a real type for `<video>`. */
        fun mimeFor(extension: String): String = when (extension.lowercase()) {
            "mp4", "m4v" -> "video/mp4"
            "webm" -> "video/webm"
            "m4a" -> "audio/mp4"
            "mp3" -> "audio/mpeg"
            "ogg" -> "audio/ogg"
            "opus" -> "audio/ogg"
            else -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension.lowercase())
                ?: "application/octet-stream"
        }

        private fun status(code: Int, reason: String) =
            WebResourceResponse("text/plain", null, code, reason, emptyMap(), ByteArrayInputStream(ByteArray(0)))

        private fun notFound() = status(404, "Not Found")
    }
}
