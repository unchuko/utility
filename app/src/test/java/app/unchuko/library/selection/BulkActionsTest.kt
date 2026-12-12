package app.unchuko.library.selection

import app.unchuko.data.entities.MediaKind
import app.unchuko.library.libraryItem
import app.unchuko.ui.selection.ItemSelection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BulkActionsTest {
    @Test
    fun deleteAndHideSummaries() {
        assertEquals("Deleted 5 · 1 couldn't be deleted", bulkDeleteMessage(5, 1))
        assertEquals("Deleted 5", bulkDeleteMessage(5, 0))
        assertEquals("Couldn't delete this file", bulkDeleteMessage(0, 1))
        assertEquals("Couldn't delete 3 files", bulkDeleteMessage(0, 3))
        assertEquals("Hid 2 · 2 couldn't be hidden", bulkHideMessage(2, 2))
        assertEquals("Couldn't hide this file", bulkHideMessage(0, 1))
    }

    @Test
    fun deleteTitleNamesTheKind() {
        assertEquals("Delete 3 videos?", bulkDeleteTitle(3, MediaKind.Video))
        assertEquals("Delete 1 song?", bulkDeleteTitle(1, MediaKind.Audio))
    }

    @Test
    fun playTargetFollowsFirstItem() {
        assertNull(selectionPlayTarget(emptyList()))
        val video = libraryItem(1, "youtube.com")
        val song = libraryItem(2, "youtube.com", kind = MediaKind.Audio)
        assertEquals(SelectionPlayTarget.Video(1), selectionPlayTarget(listOf(video, song)))
        assertEquals(SelectionPlayTarget.NowPlaying, selectionPlayTarget(listOf(song)))
    }

    @Test
    fun selectionPruneAndAllSelected() {
        val s = ItemSelection()
        s.selectAll(listOf(1, 2, 3))
        s.prune(listOf(2, 3, 4))
        assertEquals(setOf(2L, 3L), s.selected.value)
        assertTrue(ItemSelection.allSelected(s.selected.value, listOf(3, 2)))
        assertFalse(ItemSelection.allSelected(s.selected.value, listOf(2, 3, 4)))
        assertFalse(ItemSelection.allSelected(emptySet(), emptyList()))
        s.prune(emptyList())
        assertFalse(s.active.value)
    }
}
