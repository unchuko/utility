package app.unchuko.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import app.unchuko.data.entities.LibraryItem
import app.unchuko.data.entities.MediaKind
import kotlinx.coroutines.flow.Flow

@Dao
interface LibraryDao {
    @Query("SELECT * FROM library_items WHERE isHidden = 0 AND (:kind IS NULL OR kind = :kind) AND (:site IS NULL OR site = :site) AND (:query IS NULL OR title LIKE '%' || :query || '%') ORDER BY addedAt DESC")
    fun observeVisible(kind: MediaKind?, site: String?, query: String?): Flow<List<LibraryItem>>

    /** Home's "Recently added": the newest [limit] visible items, same order as [observeVisible]. */
    @Query("SELECT * FROM library_items WHERE isHidden = 0 ORDER BY addedAt DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<LibraryItem>>

    /** Home's "Continue watching": the newest [limit] visible items with a saved resume position. */
    @Query("SELECT * FROM library_items WHERE isHidden = 0 AND resumePositionMs > 0 ORDER BY addedAt DESC LIMIT :limit")
    fun observeContinueWatching(limit: Int): Flow<List<LibraryItem>>

    /** The sites of the visible items of [kind] (all kinds for null), for Library's folder chips. Unordered. */
    @Query("SELECT DISTINCT site FROM library_items WHERE isHidden = 0 AND (:kind IS NULL OR kind = :kind)")
    fun observeSites(kind: MediaKind?): Flow<List<String>>

    @Query("SELECT * FROM library_items WHERE isHidden = 1 ORDER BY addedAt DESC")
    fun observeHidden(): Flow<List<LibraryItem>>

    @Query("SELECT * FROM library_items WHERE id = :id")
    suspend fun byId(id: Long): LibraryItem?

    /**
     * Items (visible and hidden) whose mediaId is one of [ids] or whose sourceUrl is one of [urls]: the share
     * sheet's "already in your library" lookup (indexed, v5). Callers keep [ids] + [urls] within SQLite's
     * bound-variable limit: use [findByMediaIdsChunked].
     */
    @Query("SELECT * FROM library_items WHERE mediaId IN (:ids) OR sourceUrl IN (:urls)")
    suspend fun findByMediaIds(ids: List<String>, urls: List<String>): List<LibraryItem>

    @Insert
    suspend fun insert(item: LibraryItem): Long

    @Update
    suspend fun update(item: LibraryItem)

    /**
     * Fills in an earlier import in place, touching only the enrichment columns: a non-empty [sourceUrl] and a
     * [site] other than [placeholderSite] replace the row's, uploader / duration / thumbnail are set only where
     * the row has none. Only while the row is still that visible import at [contentUri] and still needs it
     * (placeholder site or no thumbnail), so a hide, unhide, delete or position save made meanwhile is kept.
     * Returns the number of rows changed (0 = the row moved on; nothing written).
     */
    @Query(
        """UPDATE library_items SET
            sourceUrl = CASE WHEN :sourceUrl = '' THEN sourceUrl ELSE :sourceUrl END,
            site = CASE WHEN :site = :placeholderSite THEN site ELSE :site END,
            uploader = COALESCE(uploader, :uploader),
            durationSec = COALESCE(durationSec, :durationSec),
            thumbnailUri = CASE WHEN thumbnailUri IS NULL OR thumbnailUri = '' THEN :thumbnailUri ELSE thumbnailUri END
        WHERE id = :id AND isHidden = 0 AND contentUri = :contentUri
            AND (site = :placeholderSite OR thumbnailUri IS NULL OR thumbnailUri = '')"""
    )
    suspend fun fillInImport(
        id: Long,
        contentUri: String,
        placeholderSite: String,
        sourceUrl: String,
        site: String,
        uploader: String?,
        durationSec: Int?,
        thumbnailUri: String?,
    ): Int

    @Query("UPDATE library_items SET isHidden = :hidden WHERE id = :id")
    suspend fun setHidden(id: Long, hidden: Boolean)

    @Query("DELETE FROM library_items WHERE id = :id")
    suspend fun delete(id: Long)

    /** Total bytes of all items (visible and hidden) of [kind]; feeds the Downloads storage overview. */
    @Query("SELECT COALESCE(SUM(sizeBytes), 0) FROM library_items WHERE kind = :kind")
    fun observeTotalSize(kind: MediaKind): Flow<Long>

    @Query("UPDATE library_items SET resumePositionMs = :positionMs WHERE id = :id")
    suspend fun setResume(id: Long, positionMs: Long)
}

/** Bound variables per [LibraryDao.findByMediaIds] call: below SQLite's old 999 default limit. */
const val SQL_IN_CHUNK = 900

/**
 * [LibraryDao.findByMediaIds] for any number of keys, [SQL_IN_CHUNK] bound variables per query (one query for
 * up to 900 keys). Duplicates are dropped first; an item matching keys in two chunks is returned once.
 */
suspend fun LibraryDao.findByMediaIdsChunked(ids: Collection<String>, urls: Collection<String> = emptyList()): List<LibraryItem> {
    val keys = ids.distinct().map { it to true } + urls.distinct().map { it to false }
    if (keys.isEmpty()) return emptyList()
    return keys.chunked(SQL_IN_CHUNK).flatMap { chunk ->
        findByMediaIds(chunk.filter { it.second }.map { it.first }, chunk.filterNot { it.second }.map { it.first })
    }.distinctBy { it.id }
}
