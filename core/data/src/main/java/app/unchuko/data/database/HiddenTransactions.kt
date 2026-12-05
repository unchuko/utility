package app.unchuko.data.database

import androidx.room.withTransaction
import app.unchuko.data.entities.LibraryItem

/**
 * Writes a hide/unhide in one transaction: the library row and every Download task pointing at it get the
 * same isHidden. If either write throws, both roll back (and the exception propagates to the caller).
 */
suspend fun UnchukoDatabase.updateItemHidden(item: LibraryItem) {
    withTransaction {
        libraryDao().update(item)
        taskDao().setHiddenForItem(item.id, item.isHidden)
    }
}
