package app.unchuko.downloads

import app.unchuko.design.components.ItemState
import app.unchuko.download.ErrorCopy

/** The actions of the Downloads selection bar, in bar order. */
enum class DownloadSelectionAction {
    /** Some selected rows are still in progress: cancel those (never deletes a file). */
    CancelDownload,

    /** Some selected rows are finished or failed: take the selection off the list (files stay in Library). */
    RemoveFromList,

    /** Some selected finished rows have a file in Library: remove them and delete their files. */
    DeleteFiles,

    /** Some selected failed rows can be retried. */
    Retry,

    /** Exactly one row is selected and it failed: its details sheet. */
    Details,
}

/**
 * What the selection holds, by kind. Only ids and counts (never titles), so a selection holding a hidden row says
 * nothing about it, and so progress ticks of a selected download don't change it (the bars don't recompose).
 */
data class DownloadSelectionSummary(
    val count: Int,
    val allSelected: Boolean,
    /** Queued, Running or Paused. */
    val active: Int,
    /** Done rows with a Library item: the files "Delete files" would delete. */
    val files: Int,
    /** Failed rows a retry can fix. */
    val retryable: Int,
    /** Finished or failed rows. */
    val inactive: Int,
    /** The selected row when exactly one is selected. */
    val singleId: Long?,
    val singleFailed: Boolean,
) {
    val actions: List<DownloadSelectionAction>
        get() = buildList {
            if (active > 0) add(DownloadSelectionAction.CancelDownload)
            if (inactive > 0) add(DownloadSelectionAction.RemoveFromList)
            if (files > 0) add(DownloadSelectionAction.DeleteFiles)
            if (retryable > 0) add(DownloadSelectionAction.Retry)
            if (singleFailed) add(DownloadSelectionAction.Details)
        }

    companion object {
        /** [selected] ids looked up in [rows] (all rows on the list, in list order); ids not on the list don't count. */
        fun of(rows: List<DownloadRow>, selected: Set<Long>): DownloadSelectionSummary {
            val picked = rows.filter { it.id in selected }
            val single = picked.singleOrNull()
            return DownloadSelectionSummary(
                count = picked.size,
                allSelected = rows.isNotEmpty() && picked.size == rows.size,
                active = picked.count { it.isActive },
                files = picked.count { it.hasFile },
                retryable = picked.count { it.state == ItemState.Failed && ErrorCopy.canRetry(it.errorKind) },
                inactive = picked.count { !it.isActive },
                singleId = single?.id,
                singleFailed = single?.state == ItemState.Failed,
            )
        }
    }
}

internal val DownloadRow.isActive: Boolean
    get() = state == ItemState.Downloading || state == ItemState.Queued || state == ItemState.Paused

/** A finished row whose file is in Library. */
internal val DownloadRow.hasFile: Boolean
    get() = state == ItemState.Done && libraryItemId != null

/** Title of the bulk remove confirmation: "Remove 4 downloads?". */
fun bulkRemoveTitle(count: Int): String = if (count == 1) "Remove 1 download?" else "Remove $count downloads?"

/**
 * Body of the bulk remove confirmation: what happens besides leaving the list, e.g.
 * "2 in progress will be cancelled. 3 files stay in Library." Null when there's nothing to add.
 */
fun bulkRemoveBody(active: Int, files: Int): String? = listOfNotNull(
    if (active > 0) "$active in progress will be cancelled." else null,
    when (files) {
        0 -> null
        1 -> "1 file stays in Library."
        else -> "$files files stay in Library."
    },
).joinToString(" ").ifEmpty { null }

/** Title of the bulk cancel confirmation: "Cancel 3 downloads?". */
fun bulkCancelTitle(count: Int): String = if (count == 1) "Cancel 1 download?" else "Cancel $count downloads?"

/** The selected rows as a confirmation showed them; confirming acts on these (see [DownloadsViewModel.remove]). */
data class DownloadSelectionSnapshot(val rows: List<DownloadRow>) {
    val summary: DownloadSelectionSummary get() = DownloadSelectionSummary.of(rows, rows.mapTo(HashSet()) { it.id })
}

/**
 * After a cancel: null when everything asked was cancelled; otherwise how many had finished meanwhile
 * ("Already finished", "2 already finished", "Cancelled 1 · 1 already finished").
 */
fun alreadyFinishedMessage(cancelled: Int, finished: Int): String? = when {
    finished == 0 -> null
    cancelled == 0 && finished == 1 -> "Already finished"
    cancelled == 0 -> "$finished already finished"
    else -> "Cancelled $cancelled · $finished already finished"
}
