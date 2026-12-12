package app.unchuko.library

import app.unchuko.data.entities.LibraryItem
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DeleteLibraryItemTest {
    private val fileDeletes = mutableListOf<Long>()
    private val files = object : LibraryFileOps {
        override suspend fun hide(item: LibraryItem) = item
        override suspend fun deleteFile(item: LibraryItem) { fileDeletes += item.id }
    }

    @Test
    fun aMissingItemCountsAsDeleted() = runTest {
        val removed = mutableListOf<Long>()
        assertTrue(deleteLibraryItem(7L, FakeLibraryDao(), files) { removed += it })
        assertEquals(emptyList<Long>(), fileDeletes)
        assertEquals(listOf(7L), removed)
    }

    @Test
    fun anExistingItemDeletesItsFile() = runTest {
        val dao = FakeLibraryDao(listOf(libraryItem(3, "youtube.com")))
        assertTrue(deleteLibraryItem(3L, dao, files))
        assertEquals(listOf(3L), fileDeletes)
    }
}
