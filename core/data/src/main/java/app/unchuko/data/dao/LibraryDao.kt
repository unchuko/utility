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

    @Query("SELECT * FROM library_items WHERE isHidden = 1 ORDER BY addedAt DESC")
    fun observeHidden(): Flow<List<LibraryItem>>

    @Query("SELECT * FROM library_items WHERE id = :id")
    suspend fun byId(id: Long): LibraryItem?

    @Insert
    suspend fun insert(item: LibraryItem): Long

    @Update
    suspend fun update(item: LibraryItem)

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
