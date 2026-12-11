package app.unchuko.library

import app.unchuko.data.entities.LibraryItem
import app.unchuko.data.entities.MediaKind
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ImportWriterTest {
    private val docUri = "content://t/Clip [abcdefghijk].mp4"
    private val file = FoundFile(docUri, "Clip [abcdefghijk].mp4", "video/mp4", 100, 1L)

    private fun oldImport(id: Long = 7, uri: String = docUri) = LibraryItem(
        id = id, sourceUrl = "", mediaId = "abcdefghijk", title = "Clip", uploader = null,
        site = ImportRules.IMPORTED_SITE, kind = MediaKind.Video, contentUri = uri, thumbnailUri = null,
        durationSec = 10, sizeBytes = 100, formatLabel = "MP4", addedAt = 5,
    )

    private fun fresh(thumb: String? = "file:///thumbs/new.jpg") = ImportRules.toLibraryItem(
        file, null, Probe(artist = "Chan"), thumb,
        EmbeddedTags(sourceUrl = "https://www.youtube.com/watch?v=abcdefghijk"),
    )!!

    private val dropped = mutableListOf<String>()

    private fun setup(vararg rows: LibraryItem): Triple<FakeLibraryDao, ImportIndex, ImportWriter> {
        val dao = FakeLibraryDao(rows.toList())
        return Triple(dao, ImportIndex(rows.toList()), ImportWriter(dao) { dropped += it })
    }

    private fun ImportIndex.row(f: FoundFile = file): LibraryItem = (match(f) as ImportMatch.Enrich).row

    @Test
    fun enrichKeepsAPositionSavedAfterTheSnapshot() = runTest {
        val (dao, index, writer) = setup(oldImport())
        val row = index.row()
        dao.setResume(7, 4321) // the player saved a position while the import was running
        assertEquals(ImportOutcome.Updated, writer.enrich(row, fresh(), madePoster = "file:///thumbs/new.jpg", index))
        val now = dao.byId(7)!!
        assertEquals(4321L, now.resumePositionMs)
        assertEquals("youtube.com", now.site)
        assertEquals("https://www.youtube.com/watch?v=abcdefghijk", now.sourceUrl)
        assertEquals("Chan", now.uploader)
        assertEquals("file:///thumbs/new.jpg", now.thumbnailUri)
        assertTrue(dropped.isEmpty())
    }

    @Test
    fun enrichLeavesARowHiddenAfterTheSnapshotAlone() = runTest {
        val (dao, index, writer) = setup(oldImport())
        val row = index.row()
        dao.update(dao.byId(7)!!.copy(contentUri = "/data/hidden/Clip.mp4", isHidden = true)) // HiddenStore.hide
        assertEquals(ImportOutcome.Already, writer.enrich(row, fresh(), madePoster = "file:///thumbs/new.jpg", index))
        val now = dao.byId(7)!!
        assertTrue(now.isHidden)
        assertEquals("/data/hidden/Clip.mp4", now.contentUri)
        assertEquals(ImportRules.IMPORTED_SITE, now.site)
        assertEquals(listOf("file:///thumbs/new.jpg"), dropped) // made this run, now unused
    }

    @Test
    fun deletedRowCountsAsAlreadyAndDropsOnlyAPosterMadeThisRun() = runTest {
        val (dao, index, writer) = setup(oldImport())
        val row = index.row()
        dao.delete(7)
        assertEquals(ImportOutcome.Already, writer.enrich(row, fresh("file:///thumbs/reused.jpg"), madePoster = null, index))
        assertTrue(dropped.isEmpty()) // reused from an earlier run: never deleted
    }

    @Test
    fun writeFailureDropsOnlyAPosterMadeThisRun() = runTest {
        val dao = object : FakeLibraryDao(listOf(oldImport())) {
            override suspend fun fillInImport(
                id: Long, contentUri: String, placeholderSite: String, sourceUrl: String, site: String,
                uploader: String?, durationSec: Int?, thumbnailUri: String?,
            ): Int = throw IllegalStateException("disk full")
        }
        val index = ImportIndex(listOf(oldImport()))
        val writer = ImportWriter(dao) { dropped += it }
        assertEquals(ImportOutcome.Failed, writer.enrich(index.row(), fresh(), madePoster = "file:///thumbs/new.jpg", index))
        assertEquals(listOf("file:///thumbs/new.jpg"), dropped)
        dropped.clear()
        val index2 = ImportIndex(listOf(oldImport()))
        assertEquals(ImportOutcome.Failed,
            writer.enrich(index2.row(), fresh("file:///thumbs/reused.jpg"), madePoster = null, index2))
        assertTrue(dropped.isEmpty())
    }

    @Test
    fun insertFailureDropsOnlyAPosterMadeThisRun() = runTest {
        val dao = object : FakeLibraryDao() {
            override suspend fun insert(item: LibraryItem): Long = throw IllegalStateException("disk full")
        }
        val index = ImportIndex(emptyList())
        val writer = ImportWriter(dao) { dropped += it }
        assertNull(writer.insert(fresh(), madePoster = "file:///thumbs/new.jpg", index))
        assertNull(writer.insert(fresh("file:///thumbs/reused.jpg"), madePoster = null, index))
        assertEquals(listOf("file:///thumbs/new.jpg"), dropped)
    }

    @Test
    fun theSameRowIsNotHitTwice() = runTest {
        val (_, index, writer) = setup(oldImport())
        assertEquals(ImportOutcome.Updated, writer.enrich(index.row(), fresh(), "file:///thumbs/new.jpg", index))
        // Same document again, and a copy elsewhere with the same dedupe key.
        assertEquals(ImportMatch.Already, index.match(file))
        assertEquals(ImportMatch.Already, index.match(file.copy(uri = "content://t2/Clip [abcdefghijk].mp4")))
    }

    @Test
    fun nothingNewIsAlreadyAndWritesNothing() = runTest {
        val (dao, index, writer) = setup(oldImport())
        val bare = ImportRules.toLibraryItem(file, null, null)!!
        assertEquals(ImportOutcome.Already, writer.enrich(index.row(), bare, madePoster = null, index))
        assertEquals(oldImport(), dao.byId(7))
        assertEquals(ImportMatch.Already, index.match(file))
        // Unreadable file: also Already.
        val index2 = ImportIndex(listOf(oldImport()))
        assertEquals(ImportOutcome.Already, writer.enrich(index2.row(), null, madePoster = null, index2))
    }

    @Test
    fun matchSkipsHiddenAndCompleteRowsAndInsertedOnes() = runTest {
        val hidden = oldImport().copy(isHidden = true, contentUri = "/data/hidden/Clip.mp4")
        val (_, index, writer) = setup(hidden)
        assertEquals(ImportMatch.Already, index.match(file)) // hidden rows are never enriched
        assertEquals(ImportMatch.New, index.match(file.copy(name = "New.mp4", uri = "content://t/New.mp4")))
        val newFile = file.copy(name = "New.mp4", uri = "content://t/New.mp4")
        val id = writer.insert(ImportRules.toLibraryItem(newFile, null, null)!!, null, index)!!
        assertTrue(id > 0)
        assertEquals(ImportMatch.Already, index.match(newFile))
    }

    @Test
    fun tallyCountsAndLabels() {
        val t = ImportTally()
        listOf(ImportOutcome.Imported, ImportOutcome.Updated, ImportOutcome.Updated, ImportOutcome.Already,
            ImportOutcome.Failed).forEach(t::add)
        assertEquals("Checked 5 of 9 · Imported 1 · Updated 2", t.progress(5, 9).label)
        assertEquals(ImportState.Finished(1, 1, 1, "hint", updated = 2), t.finished("hint"))
        assertEquals(ImportState.Finished(1, 1, 1, "hint", updated = 2, next = app.unchuko.data.entities.MediaKind.Audio),
            t.finished("hint", app.unchuko.data.entities.MediaKind.Audio))
    }
}
