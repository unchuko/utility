package app.unchuko.downloads

import app.unchuko.design.components.ItemState

/**
 * Actions available in the Downloads remove dialog.
 */
enum class RemoveOption {
    /** Cancel/remove the download (keeps library file if it exists). */
    Cancel,
    /** Remove from Downloads list only (keeps library file). */
    RemoveFromList,
    /** Remove from Downloads AND delete the library item + file. */
    DeleteFileToo,
}

/**
 * Determines which remove options to show based on the download state and library item presence.
 * - For ACTIVE/queued/paused: only Cancel
 * - For FAILED or COMPLETED without library item: only RemoveFromList
 * - For COMPLETED with library item: RemoveFromList + DeleteFileToo
 */
fun removeOptions(
    state: ItemState,
    hasLibraryItem: Boolean,
    libraryItemHidden: Boolean
): List<RemoveOption> {
    return when {
        state in listOf(ItemState.Downloading, ItemState.Queued, ItemState.Paused) -> {
            listOf(RemoveOption.Cancel)
        }
        state == ItemState.Done && hasLibraryItem -> {
            listOf(RemoveOption.RemoveFromList, RemoveOption.DeleteFileToo)
        }
        else -> {
            listOf(RemoveOption.RemoveFromList)
        }
    }
}
