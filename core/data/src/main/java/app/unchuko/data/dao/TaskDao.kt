package app.unchuko.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import app.unchuko.data.entities.DownloadTask
import app.unchuko.data.entities.TaskState
import kotlinx.coroutines.flow.Flow

@Dao
interface TaskDao {
    @Query("SELECT * FROM download_tasks ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<DownloadTask>>

    /**
     * Only the queued and running tasks. Every progress write re-runs the queries observing this table; watchers
     * that look at active tasks only shouldn't re-read the whole download history each time.
     */
    @Query("SELECT * FROM download_tasks WHERE state IN ('Queued', 'Running') ORDER BY createdAt DESC")
    fun observeActive(): Flow<List<DownloadTask>>

    /** The Downloads list: Done rows only while their library item exists and is not hidden. */
    @Query(
        "SELECT * FROM download_tasks WHERE state != 'Done' OR libraryItemId IN " +
            "(SELECT id FROM library_items WHERE isHidden = 0) ORDER BY createdAt DESC"
    )
    fun observeVisible(): Flow<List<DownloadTask>>

    /** Sets the hidden flag for all tasks referencing this library item. */
    @Query("UPDATE download_tasks SET isHidden = :hidden WHERE libraryItemId = :itemId")
    suspend fun setHiddenForItem(itemId: Long, hidden: Boolean)

    /** Deleting a library item drops its Done row(s) from Downloads. */
    @Query("DELETE FROM download_tasks WHERE libraryItemId = :itemId AND state = 'Done'")
    suspend fun deleteDoneForItem(itemId: Long)

    /**
     * → Running only if still Queued (a pause/cancel in between wins). A stale Running row (process died
     * mid-download) is also re-run so --continue resumes. Returns rows changed.
     */
    @Query("UPDATE download_tasks SET state = 'Running', errorKind = NULL, errorDetail = NULL WHERE id = :id AND state IN ('Queued', 'Running')")
    suspend fun markRunningIfQueued(id: Long): Int

    /**
     * Running → Queued (clearing the stale progress line) before its work is replaced with new constraints.
     * Conditional so a worker that just finished (Done/Failed) or a user pause/cancel is never overwritten.
     */
    @Query("UPDATE download_tasks SET state = 'Queued', statusLine = '' WHERE id = :id AND state = 'Running'")
    suspend fun requeueIfRunning(id: Long): Int

    /**
     * The worker's start gate: a rule (While charging / Wi-Fi only) is unmet, so the row goes (back) to Queued
     * with a "Waiting for …" line instead of running. Conditional so a pause/cancel/finish in between wins.
     */
    @Query("UPDATE download_tasks SET state = 'Queued', statusLine = :statusLine WHERE id = :id AND state IN ('Queued', 'Running')")
    suspend fun deferIfActive(id: Long, statusLine: String): Int

    @Query("SELECT * FROM download_tasks WHERE id = :id")
    suspend fun byId(id: Long): DownloadTask?

    /** URLs of the tasks still to finish (Queued, Running, Paused): the share sheet marks them "Downloading". */
    @Query("SELECT url FROM download_tasks WHERE state IN ('Queued', 'Running', 'Paused')")
    suspend fun activeUrls(): List<String>

    @Insert
    suspend fun insert(task: DownloadTask): Long

    @Update
    suspend fun update(task: DownloadTask)

    @Query("UPDATE download_tasks SET progress = :progress, statusLine = :statusLine WHERE id = :id")
    suspend fun setProgress(id: Long, progress: Float, statusLine: String)

    /** The download ticker's write: only while the row is still Running (not after a pause/requeue). */
    @Query("UPDATE download_tasks SET progress = :progress, statusLine = :statusLine WHERE id = :id AND state = 'Running'")
    suspend fun setProgressIfRunning(id: Long, progress: Float, statusLine: String): Int

    @Query("DELETE FROM download_tasks WHERE id = :id")
    suspend fun delete(id: Long)
}
