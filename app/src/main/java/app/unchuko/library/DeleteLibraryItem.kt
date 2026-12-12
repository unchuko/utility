package app.unchuko.library

import app.unchuko.data.dao.LibraryDao
import app.unchuko.data.entities.LibraryItem

/**
 * Deletes the library item [itemId] (see below). An item that no longer exists counts as deleted (true, and
 * [onRemoved] still runs to drop what referred to it); false only if its file couldn't be deleted.
 */
suspend fun deleteLibraryItem(
    itemId: Long,
    dao: LibraryDao,
    files: LibraryFileOps,
    onRemoved: suspend (itemId: Long) -> Unit = {},
): Boolean {
    // Already gone (deleted elsewhere): nothing left to delete, so it counts as deleted, not as a failure.
    val item = dao.byId(itemId) ?: run {
        onRemoved(itemId)
        return true
    }
    return deleteLibraryItem(item, dao, files, onRemoved)
}

/**
 * Deletes a library item: file, subtitles (via LibraryFileOps), and DB row.
 * Returns true if deleted, false if the file couldn't be deleted.
 * Resume state is automatically removed when the DAO row is deleted.
 */
suspend fun deleteLibraryItem(
    item: LibraryItem,
    dao: LibraryDao,
    files: LibraryFileOps,
    onRemoved: suspend (itemId: Long) -> Unit = {},
): Boolean {
    val deleted = try {
        files.deleteFile(item)
        true
    } catch (e: SecurityException) {
        false // not our MediaStore row any more (e.g. after a reinstall)
    } catch (e: IllegalArgumentException) {
        false // malformed/unknown URI
    } catch (e: IllegalStateException) {
        false // provider/volume unavailable
    } catch (e: java.io.IOException) {
        false // private file could not be deleted
    }
    if (deleted) {
        dao.delete(item.id)
        onRemoved(item.id)
    }
    return deleted
}
