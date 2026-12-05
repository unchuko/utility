package app.unchuko.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException

class ContentRemoverTest {
    private class Fake(
        private val document: Boolean,
        private val sidecarResult: () -> Unit = {},
        private val docResult: () -> Boolean = { true },
    ) : ContentRemover {
        val calls = mutableListOf<String>()
        override fun isDocument(uri: String) = document
        override fun deleteDocument(uri: String): Boolean { calls += "doc"; return docResult() }
        override fun deleteRow(uri: String) {
            calls += "row"
            // What a DocumentsProvider does for ContentResolver.delete: must never be reached for documents.
            if (document) throw UnsupportedOperationException("Delete not supported")
        }
        override fun deleteSidecarOf(uri: String, sidecarName: String) { calls += "sidecar:$sidecarName"; sidecarResult() }
    }

    @Test
    fun documentsGoThroughDeleteDocument() {
        val f = Fake(document = true)
        removeContent(f, "content://com.android.externalstorage.documents/tree/x/document/y")
        assertEquals(listOf("doc"), f.calls)
    }

    @Test
    fun mediaStoreRowsUseResolverDelete() {
        val f = Fake(document = false)
        removeContent(f, "content://media/external/video/media/1")
        assertEquals(listOf("row"), f.calls)
    }

    @Test
    fun documentNotDeletedOrUnsupportedBecomesIOException() {
        assertThrows(IOException::class.java) { removeContent(Fake(true) { false }, "u") }
        assertThrows(IOException::class.java) { removeContent(Fake(true) { throw UnsupportedOperationException() }, "u") }
    }

    @Test
    fun securityExceptionPassesThrough() {
        assertThrows(SecurityException::class.java) { removeContent(Fake(true) { throw SecurityException() }, "u") }
    }

    @Test
    fun documentRemovalAlsoRemovesSidecarAfterMedia() {
        val f = Fake(document = true)
        removeContentAndSidecar(f, "u", "Song [abc].m4a")
        assertEquals(listOf("doc", "sidecar:Song [abc].info.json"), f.calls)
    }

    @Test
    fun sidecarFailureNeverFailsRemoval() {
        val f = Fake(document = true, sidecarResult = { throw SecurityException() })
        removeContentAndSidecar(f, "u", "a.mp4")
        assertEquals(listOf("doc", "sidecar:a.info.json"), f.calls)
    }

    @Test
    fun sidecarUntouchedWhenMediaRemovalFails() {
        val f = Fake(document = true, docResult = { false })
        assertThrows(IOException::class.java) { removeContentAndSidecar(f, "u", "a.mp4") }
        assertEquals(listOf("doc"), f.calls)
    }

    @Test
    fun noSidecarForMediaStoreRowsOrUnknownName() {
        val row = Fake(document = false)
        removeContentAndSidecar(row, "u", "a.mp4")
        assertEquals(listOf("row"), row.calls)
        val unnamed = Fake(document = true)
        removeContentAndSidecar(unnamed, "u", null)
        assertEquals(listOf("doc"), unnamed.calls)
    }
}
