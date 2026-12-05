package app.unchuko.download

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import app.unchuko.data.entities.LibraryItem
import app.unchuko.data.entities.MediaKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileNotFoundException

/**
 * Moves library items between the shared library and app-private storage (filesDir/hidden/).
 * Returns the updated item; persisting it (LibraryDao.update) is the caller's job.
 */
class HiddenStore(
    private val context: Context,
    private val publisher: Publisher = MediaStorePublisher(context),
    private val remover: ContentRemover = AndroidContentRemover(context),
) : app.unchuko.settings.UnhideFiles {
    private val dir: File get() = DownloadPaths.hiddenDir(context).apply { mkdirs() }

    suspend fun hide(item: LibraryItem): LibraryItem = withContext(Dispatchers.IO) {
        if (item.isHidden) return@withContext item
        val source = Uri.parse(item.contentUri)
        val sourceName = displayName(source)
        val name = sourceName ?: "${item.id}.${if (item.kind == MediaKind.Audio) "m4a" else "mp4"}"
        val target = MediaStorePublisher.uniqueFile(dir, name)
        try {
            if (source.scheme == "content") {
                val resolver = context.contentResolver
                val input = resolver.openInputStream(source) ?: throw FileNotFoundException(item.contentUri)
                input.use { i -> target.outputStream().use { i.copyTo(it) } }
                // MediaStore row or imported SAF document; throws if we can't delete it (the copy is rolled back).
                // An imported document's `.info.json` goes too, best effort, once the media is gone.
                removeContentAndSidecar(remover, item.contentUri, sourceName)
            } else {
                val file = File(source.path ?: item.contentUri)
                file.copyTo(target)
                file.delete()
            }
        } catch (e: Exception) {
            target.delete() // never leave a half-hidden duplicate behind
            throw e
        }
        item.copy(contentUri = target.absolutePath, isHidden = true)
    }

    /** Publishes a copy of the private file to the shared library; the private file stays (see ItemUnhider). */
    override suspend fun publishCopy(item: LibraryItem): String = withContext(Dispatchers.IO) {
        val private = File(item.contentUri)
        // Publisher deletes what it is given, so hand it a staged copy.
        val staged = File(File(context.cacheDir, "unhide").apply { mkdirs() }, private.name)
        private.copyTo(staged, overwrite = true)
        try {
            publisher.publish(staged, item.kind, hidden = false)
        } finally {
            staged.delete()
        }
    }

    /** Rollback of [publishCopy]. */
    override suspend fun deletePublished(uri: String) {
        withContext(Dispatchers.IO) {
            val parsed = Uri.parse(uri)
            if (parsed.scheme == "content") context.contentResolver.delete(parsed, null, null)
            else File(parsed.path ?: uri).delete()
        }
    }

    override suspend fun deletePrivate(item: LibraryItem) {
        withContext(Dispatchers.IO) { File(item.contentUri).delete() }
    }

    private fun displayName(uri: Uri): String? = when (uri.scheme) {
        "content" -> context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        else -> uri.lastPathSegment ?: File(uri.toString()).name
    }
}
