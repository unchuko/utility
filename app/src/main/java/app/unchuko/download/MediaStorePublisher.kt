package app.unchuko.download

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import app.unchuko.data.entities.MediaKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/**
 * Copies a staged file into the shared library (Movies/Unchuko or Music/Unchuko) and deletes the staged
 * file. Hidden items go to the app-private hidden dir instead and the private path is returned.
 */
class MediaStorePublisher(private val context: Context) : Publisher {

    override suspend fun publish(file: File, kind: MediaKind, hidden: Boolean): String =
        withContext(Dispatchers.IO) {
            if (hidden) {
                val target = uniqueFile(DownloadPaths.hiddenDir(context).apply { mkdirs() }, file.name)
                file.copyTo(target)
                file.delete()
                return@withContext target.absolutePath
            }
            val uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) insertScoped(file, kind) else insertLegacy(file, kind)
            file.delete()
            uri.toString()
        }

    private fun insertScoped(file: File, kind: MediaKind): Uri {
        val resolver = context.contentResolver
        val collection = when (kind) {
            MediaKind.Video -> MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            MediaKind.Audio -> MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        }
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, file.name)
            put(MediaStore.MediaColumns.MIME_TYPE, mimeOf(file, kind))
            put(MediaStore.MediaColumns.RELATIVE_PATH, "${publicDir(kind)}/$FOLDER")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(collection, values) ?: throw IOException("MediaStore insert failed")
        try {
            val out = resolver.openOutputStream(uri) ?: throw IOException("Cannot open $uri")
            out.use { o -> file.inputStream().use { it.copyTo(o) } }
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            return uri
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
    }

    @Suppress("DEPRECATION") // API 26–28: no scoped storage; needs WRITE_EXTERNAL_STORAGE (maxSdk 28).
    private fun insertLegacy(file: File, kind: MediaKind): Uri {
        val dir = File(Environment.getExternalStoragePublicDirectory(publicDir(kind)), FOLDER).apply { mkdirs() }
        val target = uniqueFile(dir, file.name)
        file.copyTo(target)
        val collection = when (kind) {
            MediaKind.Video -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            MediaKind.Audio -> MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        }
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DATA, target.absolutePath)
            put(MediaStore.MediaColumns.DISPLAY_NAME, target.name)
            put(MediaStore.MediaColumns.MIME_TYPE, mimeOf(target, kind))
        }
        return context.contentResolver.insert(collection, values) ?: Uri.fromFile(target)
    }

    private fun publicDir(kind: MediaKind) = when (kind) {
        MediaKind.Video -> Environment.DIRECTORY_MOVIES
        MediaKind.Audio -> Environment.DIRECTORY_MUSIC
    }

    companion object {
        const val FOLDER = "Unchuko"

        internal fun mimeOf(file: File, kind: MediaKind): String {
            val ext = file.extension.lowercase()
            return mimeFor(ext, kind, MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext))
        }

        /**
         * MIME that MediaStore accepts for the target collection: Audio rejects `video/...` (e.g. a webm/m4a
         * audio-only file guessed as video/webm) on API 29+, and vice versa. Pure for testing.
         */
        internal fun mimeFor(extension: String, kind: MediaKind, guessed: String?): String {
            val ext = extension.lowercase()
            return when (kind) {
                MediaKind.Audio -> guessed?.takeIf { it.startsWith("audio/") } ?: when (ext) {
                    "" , "mp3" -> "audio/mpeg"
                    "opus", "ogg", "oga" -> "audio/ogg"
                    "m4a", "mp4" -> "audio/mp4"
                    "aac" -> "audio/aac"
                    "mka" -> "audio/x-matroska"
                    "flac" -> "audio/flac"
                    "wav" -> "audio/wav"
                    else -> "audio/$ext"
                }
                MediaKind.Video -> guessed?.takeIf { it.startsWith("video/") } ?: when (ext) {
                    "", "mp4", "m4v" -> "video/mp4"
                    "mkv" -> "video/x-matroska"
                    "mov" -> "video/quicktime"
                    "ts", "m2ts" -> "video/mp2t"
                    "flv" -> "video/x-flv"
                    "3gp" -> "video/3gpp"
                    else -> "video/$ext"
                }
            }
        }

        internal fun uniqueFile(dir: File, name: String): File {
            var candidate = File(dir, name)
            var n = 1
            while (candidate.exists()) {
                candidate = File(dir, "${name.substringBeforeLast('.')} ($n).${name.substringAfterLast('.', "")}".removeSuffix("."))
                n++
            }
            return candidate
        }
    }
}
