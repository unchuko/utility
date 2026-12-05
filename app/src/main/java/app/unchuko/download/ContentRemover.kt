package app.unchuko.download

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import app.unchuko.library.ImportRules
import java.io.IOException

/** Deletes a shared-storage source: SAF documents (imported items) vs MediaStore rows need different calls. */
interface ContentRemover {
    fun isDocument(uri: String): Boolean
    /** True when the document provider deleted it. */
    fun deleteDocument(uri: String): Boolean
    fun deleteRow(uri: String)
    /** Deletes the document named [sidecarName] next to document [uri]; may throw. */
    fun deleteSidecarOf(uri: String, sidecarName: String)
}

/**
 * Removes [uri]. A documents provider throws UnsupportedOperationException from `ContentResolver.delete`, so
 * documents go through `DocumentsContract.deleteDocument`; a false result becomes an IOException.
 */
fun removeContent(remover: ContentRemover, uri: String) {
    if (remover.isDocument(uri)) {
        val deleted = try {
            remover.deleteDocument(uri)
        } catch (e: UnsupportedOperationException) {
            throw IOException("Document can't be deleted", e)
        } catch (e: IllegalArgumentException) {
            throw IOException("Document can't be deleted", e)
        }
        if (!deleted) throw IOException("Document not deleted")
    } else {
        remover.deleteRow(uri)
    }
}

/**
 * [removeContent], then (documents only, [fileName] known) the yt-dlp `.info.json` next to it. The sidecar
 * is best effort: it runs only after the media is gone and its failure never fails the removal.
 */
fun removeContentAndSidecar(remover: ContentRemover, uri: String, fileName: String?) {
    val isDocument = remover.isDocument(uri)
    removeContent(remover, uri)
    if (isDocument && !fileName.isNullOrEmpty()) {
        runCatching { remover.deleteSidecarOf(uri, ImportRules.sidecarNameFor(fileName)) }
    }
}

/** Document id of a file next to [docId] (path-style ids such as "primary:Movies/Unchuko/a.mp4"). */
fun siblingDocumentId(docId: String, name: String): String =
    if ('/' in docId) docId.substringBeforeLast('/') + "/" + name else docId.substringBefore(':') + ":" + name

class AndroidContentRemover(private val context: Context) : ContentRemover {
    override fun isDocument(uri: String): Boolean = DocumentsContract.isDocumentUri(context, Uri.parse(uri))
    override fun deleteDocument(uri: String): Boolean =
        DocumentsContract.deleteDocument(context.contentResolver, Uri.parse(uri))
    override fun deleteRow(uri: String) {
        // Throws (Recoverable)SecurityException if we no longer own the row, e.g. after a reinstall.
        context.contentResolver.delete(Uri.parse(uri), null, null)
    }

    /** The yt-dlp `.info.json` next to an imported document, if the tree has one. */
    override fun deleteSidecarOf(uri: String, sidecarName: String) {
        val doc = Uri.parse(uri)
        val tree = DocumentsContract.buildTreeDocumentUri(doc.authority, DocumentsContract.getTreeDocumentId(doc))
        val sibling = DocumentsContract.buildDocumentUriUsingTree(
            tree, siblingDocumentId(DocumentsContract.getDocumentId(doc), sidecarName),
        )
        DocumentsContract.deleteDocument(context.contentResolver, sibling)
    }
}
