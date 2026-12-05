package app.unchuko.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException

class ContentRemoverTest {
    private class Fake(
        private val document: Boolean,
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
}
