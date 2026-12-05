package app.unchuko.downloads

import app.unchuko.design.components.ItemState
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Tests for removeOptions: determines which actions appear in the Downloads remove dialog.
 */
class RemoveOptionsTest {

    @Test
    fun activeDownloadShowsOnlyCancel() {
        val options = removeOptions(ItemState.Downloading, hasLibraryItem = false, libraryItemHidden = false)
        assertEquals(listOf(RemoveOption.Cancel), options)
    }

    @Test
    fun queuedDownloadShowsOnlyCancel() {
        val options = removeOptions(ItemState.Queued, hasLibraryItem = false, libraryItemHidden = false)
        assertEquals(listOf(RemoveOption.Cancel), options)
    }

    @Test
    fun pausedDownloadShowsOnlyCancel() {
        val options = removeOptions(ItemState.Paused, hasLibraryItem = false, libraryItemHidden = false)
        assertEquals(listOf(RemoveOption.Cancel), options)
    }

    @Test
    fun failedDownloadShowsOnlyRemove() {
        val options = removeOptions(ItemState.Failed, hasLibraryItem = false, libraryItemHidden = false)
        assertEquals(listOf(RemoveOption.RemoveFromList), options)
    }

    @Test
    fun completedWithoutLibraryItemShowsOnlyRemove() {
        val options = removeOptions(ItemState.Done, hasLibraryItem = false, libraryItemHidden = false)
        assertEquals(listOf(RemoveOption.RemoveFromList), options)
    }

    @Test
    fun completedWithVisibleLibraryItemShowsBothOptions() {
        val options = removeOptions(ItemState.Done, hasLibraryItem = true, libraryItemHidden = false)
        assertEquals(
            listOf(RemoveOption.RemoveFromList, RemoveOption.DeleteFileToo),
            options
        )
    }

    @Test
    fun completedWithHiddenLibraryItemShowsBothOptions() {
        val options = removeOptions(ItemState.Done, hasLibraryItem = true, libraryItemHidden = true)
        assertEquals(
            listOf(RemoveOption.RemoveFromList, RemoveOption.DeleteFileToo),
            options
        )
    }
}
