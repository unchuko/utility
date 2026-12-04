package app.unchuko.player

import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import app.unchuko.data.entities.LibraryItem
import app.unchuko.download.DownloadPaths
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/** File facts for library items: extension, playable URI, sidecar files (.lrc / .vtt). */
object MediaFiles {
    /** Extensions the Media3 player handles (video and music). */
    val PLAYABLE = setOf(
        // Video containers
        "mp4", "webm", "mkv", "mov", "ts", "m2ts", "flv", "3gp",
        // Audio containers
        "m4a", "mp3", "ogg", "opus", "mka", "aac", "flac", "wav"
    )

    private const val MAX_SIDECAR_BYTES = 1L shl 20

    /** Lower-case extension from the file path or the MediaStore display name / MIME type; null if unknown. */
    suspend fun extensionOf(context: Context, item: LibraryItem): String? = withContext(Dispatchers.IO) {
        val uri = Uri.parse(item.contentUri)
        if (uri.scheme == ContentResolver.SCHEME_CONTENT) {
            val name = displayName(context, uri)
            name?.substringAfterLast('.', "")?.lowercase()?.takeIf { it.isNotEmpty() }
                ?: context.contentResolver.safeType(uri)?.let { MimeTypeMap.getSingleton().getExtensionFromMimeType(it) }
        } else {
            File(uri.path ?: item.contentUri).extension.lowercase().takeIf { it.isNotEmpty() }
        }
    }

    /** True unless the extension is known and outside [PLAYABLE]. */
    fun isPlayable(extension: String?): Boolean = extension == null || extension in PLAYABLE

    /** URI for players / intents: content URIs as-is, private paths as file URIs. */
    fun playableUri(item: LibraryItem): Uri {
        val uri = Uri.parse(item.contentUri)
        return if (uri.scheme == null) Uri.fromFile(File(item.contentUri)) else uri
    }

    /**
     * Text of the sidecar with the same base name and extension [ext] (e.g. "lrc", "vtt"), or null.
     * Private files: next to the file, inside filesDir/hidden only. MediaStore items: same DISPLAY_NAME base in
     * the same RELATIVE_PATH (API 29+); anything not resolvable gives null.
     */
    suspend fun readSidecar(context: Context, item: LibraryItem, ext: String): String? = withContext(Dispatchers.IO) {
        try {
            val uri = Uri.parse(item.contentUri)
            if (uri.scheme == ContentResolver.SCHEME_CONTENT) readMediaStoreSidecar(context, uri, ext)
            else readFileSidecar(context, File(uri.path ?: item.contentUri), ext)
        } catch (_: IOException) {
            null
        } catch (_: SecurityException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private fun readFileSidecar(context: Context, file: File, ext: String): String? {
        val root = DownloadPaths.hiddenDir(context).canonicalFile
        val sidecar = File(file.parentFile, "${file.nameWithoutExtension}.$ext").canonicalFile
        if (!sidecar.path.startsWith(root.path + File.separator) || !sidecar.isFile) return null
        if (sidecar.length() > MAX_SIDECAR_BYTES) return null
        return sidecar.readText()
    }

    private fun readMediaStoreSidecar(context: Context, uri: Uri, ext: String): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val resolver = context.contentResolver
        val (name, relativePath) = resolver.query(
            uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.RELATIVE_PATH), null, null, null,
        )?.use { c -> if (c.moveToFirst()) (c.getString(0) to c.getString(1)) else null } ?: return null
        if (name == null || relativePath == null) return null
        val sidecarName = name.substringBeforeLast('.') + ".$ext"
        val files = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL)
        val id = resolver.query(
            files, arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.SIZE),
            "${MediaStore.MediaColumns.DISPLAY_NAME} = ? AND ${MediaStore.MediaColumns.RELATIVE_PATH} = ?",
            arrayOf(sidecarName, relativePath), null,
        )?.use { c ->
            if (c.moveToFirst() && (c.isNull(1) || c.getLong(1) <= MAX_SIDECAR_BYTES)) c.getLong(0) else null
        } ?: return null
        return resolver.openInputStream(ContentUris.withAppendedId(files, id))?.use { it.reader().readText() }
    }

    private fun displayName(context: Context, uri: Uri): String? = try {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    } catch (_: RuntimeException) {
        null
    }

    private fun ContentResolver.safeType(uri: Uri): String? = try {
        getType(uri)
    } catch (_: RuntimeException) {
        null
    }
}
