package app.unchuko.downloads

import app.unchuko.design.components.ItemState
import app.unchuko.downloads.DownloadSelectionAction.CancelDownload
import app.unchuko.downloads.DownloadSelectionAction.DeleteFiles
import app.unchuko.downloads.DownloadSelectionAction.Details
import app.unchuko.downloads.DownloadSelectionAction.RemoveFromList
import app.unchuko.downloads.DownloadSelectionAction.Retry
import app.unchuko.engine.DownloadErrorKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

/** Which actions the selection bar offers for a mix, and the bulk confirmation copy. */
class DownloadSelectionTest {
    private fun row(id: Long, state: ItemState, libraryItemId: Long? = null, kind: DownloadErrorKind? = null) =
        DownloadRow(
            id = id, title = "Video $id", status = "", state = state, progress = null, thumbnail = null,
            site = "youtube.com", errorKind = kind, libraryItemId = libraryItemId, isHidden = false,
        )

    private val running = row(1, ItemState.Downloading)
    private val queued = row(2, ItemState.Queued)
    private val paused = row(3, ItemState.Paused)
    private val failed = row(4, ItemState.Failed, kind = DownloadErrorKind.Unknown)
    private val unavailable = row(5, ItemState.Failed, kind = DownloadErrorKind.Unavailable)
    private val done = row(6, ItemState.Done, libraryItemId = 60)
    private val doneNoFile = row(7, ItemState.Done)
    private val all = listOf(running, queued, paused, failed, unavailable, done, doneNoFile)

    private fun actionsFor(vararg picked: DownloadRow) =
        DownloadSelectionSummary.of(all, picked.map { it.id }.toSet()).actions

    @Test
    fun actionsFollowTheMix() {
        assertEquals(listOf(CancelDownload), actionsFor(running, queued, paused))
        assertEquals(listOf(RemoveFromList, DeleteFiles), actionsFor(done))
        assertEquals(listOf(RemoveFromList), actionsFor(doneNoFile))
        assertEquals(listOf(RemoveFromList, Retry, Details), actionsFor(failed))
        assertEquals(listOf(RemoveFromList, Details), actionsFor(unavailable)) // can't be retried
        assertEquals(listOf(RemoveFromList, Retry), actionsFor(failed, unavailable)) // Details: one row only
        assertEquals(
            listOf(CancelDownload, RemoveFromList, DeleteFiles, Retry),
            actionsFor(*all.toTypedArray()),
        )
    }

    @Test
    fun summaryCountsOnlyRowsOnTheList() {
        val s = DownloadSelectionSummary.of(all, setOf(1, 6, 99))
        assertEquals(2, s.count)
        assertEquals(1, s.active)
        assertEquals(1, s.files)
        assertNull(s.singleId)
        assertFalse(s.allSelected)
        assertEquals(6L, DownloadSelectionSummary.of(all, setOf(6)).singleId)
        assertEquals(true, DownloadSelectionSummary.of(all, all.map { it.id }.toSet()).allSelected)
    }

    @Test
    fun bulkRemoveCopy() {
        assertEquals("Remove 4 downloads?", bulkRemoveTitle(4))
        assertEquals("Remove 1 download?", bulkRemoveTitle(1))
        assertEquals("2 in progress will be cancelled. 3 files stay in Library.", bulkRemoveBody(active = 2, files = 3))
        assertEquals("1 file stays in Library.", bulkRemoveBody(active = 0, files = 1))
        assertEquals("1 in progress will be cancelled.", bulkRemoveBody(active = 1, files = 0))
        assertNull(bulkRemoveBody(active = 0, files = 0))
        assertEquals("Cancel 3 downloads?", bulkCancelTitle(3))
    }
}
