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
            // Safety net: an audio-only file never goes into the Video collection (MediaProvider rejects it).
            val collectionKind = LibraryMapping.collectionKind(file, kind)
            if (hidden) {
                val target = uniqueFile(DownloadPaths.hiddenDir(context).apply { mkdirs() }, file.name)
                file.copyTo(target)
                file.delete()
                return@withContext target.absolutePath
            }
            val uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) insertScoped(file, collectionKind) else insertLegacy(file, collectionKind)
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
            val name = publishedName(file.name, kind)
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, mimeOf(File(name), kind))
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
        val target = uniqueFile(dir, publishedName(file.name, kind))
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

        /**
         * DISPLAY_NAME for the collection. MediaProvider (API 30+) appends the MIME's own extension when the name's
         * extension maps to a different MIME, so an audio-only `x.mp4` sent as `audio/mp4` could become
         * `x.mp4.m4a`. Audio in an MPEG-4 or Matroska container gets that container's audio extension instead
         * (same bytes, same container): `.m4a`, `.mka`. Every other name is unchanged: audio extensions already
         * pair with the MIME MimeTypeMap gives them, which [mimeFor] prefers.
         */
        internal fun publishedName(name: String, kind: MediaKind): String {
            if (kind != MediaKind.Audio || '.' !in name) return name
            val audioExt = AUDIO_CONTAINER_EXT[name.substringAfterLast('.').lowercase()] ?: return name
            return "${name.substringBeforeLast('.')}.$audioExt"
        }

        private val AUDIO_CONTAINER_EXT = mapOf("mp4" to "m4a", "m4v" to "m4a", "mov" to "m4a", "mkv" to "mka")

        internal fun mimeOf(file: File, kind: MediaKind): String {
            val ext = file.extension.lowercase()
            return mimeFor(ext, kind, MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext))
        }

        /**
         * MIME that MediaStore accepts for the target collection: Audio rejects `video/...` (e.g. a webm/m4a
         * audio-only file guessed as video/webm) on API 29+, and vice versa. MediaProvider also throws
         * "Unsupported MIME type" for a MIME it has no extension for (e.g. `video/m4a`), so this never builds
         * `<kind>/<ext>`: every extension the app can produce is mapped, anything else gets a safe default.
         * An audio-only extension always gets its audio MIME, even for [MediaKind.Video]. Pure for testing.
         */
        internal fun mimeFor(extension: String, kind: MediaKind, guessed: String?): String {
            val ext = extension.lowercase()
            val audioOnly = ext in LibraryMapping.AUDIO_EXT
            return if (kind == MediaKind.Audio || audioOnly) {
                guessed?.takeIf { it.startsWith("audio/") } ?: when (ext) {
                    "m4a", "m4b", "mp4", "m4v", "mov" -> "audio/mp4"
                    "opus", "ogg", "oga" -> "audio/ogg"
                    "aac" -> "audio/aac"
                    "mka", "mkv" -> "audio/x-matroska"
                    "webm", "weba" -> "audio/webm"
                    "flac" -> "audio/flac"
                    "wav" -> "audio/wav"
                    "aiff" -> "audio/x-aiff"
                    "3gp" -> "audio/3gpp"
                    else -> "audio/mpeg" // "", "mp3", unknown
                }
            } else {
                guessed?.takeIf { it.startsWith("video/") } ?: when (ext) {
                    "mkv" -> "video/x-matroska"
                    "webm" -> "video/webm"
                    "mov" -> "video/quicktime"
                    "ts", "m2ts" -> "video/mp2t"
                    "flv" -> "video/x-flv"
                    "3gp" -> "video/3gpp"
                    "avi" -> "video/avi"
                    "ogg", "ogv" -> "video/ogg"
                    else -> "video/mp4" // "", "mp4", "m4v", unknown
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
