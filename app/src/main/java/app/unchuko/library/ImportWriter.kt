package app.unchuko.library

import app.unchuko.data.dao.LibraryDao
import app.unchuko.data.entities.LibraryItem
import kotlinx.coroutines.CancellationException

/** What one found file came to. */
enum class ImportOutcome { Imported, Updated, Already, Failed }

/** What a found file is to the library when its turn comes. */
sealed interface ImportMatch {
    data object New : ImportMatch
    data object Already : ImportMatch
    /** An earlier import to fill in (see [ImportRules.needsEnrichment]); [row] is the run's snapshot of it. */
    data class Enrich(val row: LibraryItem) : ImportMatch
}

/**
 * The library as one import run sees it: rows by document and by dedupe key, plus the rows this run already
 * inserted or tried to fill in (never hit twice, e.g. by a second copy with the same key).
 */
class ImportIndex(existing: List<LibraryItem>) {
    private val byUri = HashMap<String, LibraryItem>()
    private val byKey = HashMap<String, LibraryItem>()
    private val touched = HashSet<Long>()

    init {
        // Hidden first so a visible row wins when both share a dedupe key.
        existing.sortedBy { !it.isHidden }.forEach(::index)
    }

    private fun index(item: LibraryItem) {
        byUri[item.contentUri] = item
        byKey[ImportRules.dedupeKey(item.mediaId, item.sizeBytes)] = item
    }

    fun match(file: FoundFile): ImportMatch {
        val row = ImportRules.findExisting(file, byUri, byKey) ?: return ImportMatch.New
        return if (row.id in touched || !ImportRules.needsEnrichment(row, file)) ImportMatch.Already
        else ImportMatch.Enrich(row)
    }

    fun inserted(item: LibraryItem) {
        index(item)
        touched += item.id
    }

    fun handled(id: Long) {
        touched += id
    }
}

/**
 * Database writes for one import run. [dropPoster] deletes a poster file; it is only ever given a poster
 * made in this run (`madePoster`), never one reused from an earlier run.
 */
class ImportWriter(private val dao: LibraryDao, private val dropPoster: (String) -> Unit) {
    /** Inserts a new item; its id, or null when it couldn't be stored. */
    suspend fun insert(item: LibraryItem, madePoster: String?, index: ImportIndex): Long? {
        val id = try {
            dao.insert(item)
        } catch (e: CancellationException) {
            madePoster?.let(dropPoster)
            throw e
        } catch (_: Exception) {
            madePoster?.let(dropPoster)
            return null
        }
        index.inserted(item.copy(id = id))
        return id
    }

    /**
     * Fills in [row] (the run's snapshot) with what [fresh] (null = unreadable) adds, by a column-only update
     * that keeps whatever else the row has now (position, hidden, document). [ImportOutcome.Already] when
     * there's nothing new, or when the row was hidden, moved or deleted since the snapshot.
     */
    suspend fun enrich(row: LibraryItem, fresh: LibraryItem?, madePoster: String?, index: ImportIndex): ImportOutcome {
        index.handled(row.id)
        val want = fresh?.let { ImportRules.enriched(row, it) }
        if (want == null || want == row) {
            madePoster?.let(dropPoster)
            return ImportOutcome.Already
        }
        val changed = try {
            dao.fillInImport(
                id = row.id,
                contentUri = row.contentUri,
                placeholderSite = ImportRules.IMPORTED_SITE,
                sourceUrl = want.sourceUrl,
                site = want.site,
                uploader = want.uploader,
                durationSec = want.durationSec,
                thumbnailUri = want.thumbnailUri,
            )
        } catch (e: CancellationException) {
            madePoster?.let(dropPoster)
            throw e
        } catch (_: Exception) {
            madePoster?.let(dropPoster)
            return ImportOutcome.Failed
        }
        if (changed == 0) {
            madePoster?.let(dropPoster)
            return ImportOutcome.Already
        }
        // The row may have got a thumbnail meanwhile (the update keeps it): then the new poster is unused.
        if (madePoster != null) {
            // The write already committed: a failed re-read must not fail the run; keep the poster in that case.
            val current = try {
                dao.byId(row.id)?.thumbnailUri
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                madePoster
            }
            if (current != madePoster) dropPoster(madePoster)
        }
        return ImportOutcome.Updated
    }
}

/** Running counts of one import run and the progress / summary states they give. */
class ImportTally {
    private var imported = 0
    private var updated = 0
    private var already = 0
    private var failed = 0

    fun add(outcome: ImportOutcome) {
        when (outcome) {
            ImportOutcome.Imported -> imported++
            ImportOutcome.Updated -> updated++
            ImportOutcome.Already -> already++
            ImportOutcome.Failed -> failed++
        }
    }

    fun progress(done: Int, total: Int) = ImportState.Importing(done, total, imported, updated)

    fun finished(hint: String?, next: app.unchuko.data.entities.MediaKind? = null) =
        ImportState.Finished(imported, already, failed, hint, updated, next)
}
