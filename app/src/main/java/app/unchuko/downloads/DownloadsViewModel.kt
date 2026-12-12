package app.unchuko.downloads

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.unchuko.data.entities.DownloadTask
import app.unchuko.data.entities.TaskState
import app.unchuko.data.settings.DownloadSettings
import app.unchuko.design.components.ItemState
import app.unchuko.download.DeviceConditions
import app.unchuko.download.ErrorCopy
import app.unchuko.download.UnmetRules
import app.unchuko.engine.DownloadErrorKind
import app.unchuko.engine.UpdateOutcome
import app.unchuko.library.selection.bulkDeleteMessage
import app.unchuko.player.HIDDEN_TITLE
import app.unchuko.ui.selection.ItemSelection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Side effects of the Downloads screen (queue, engine update, settings). */
interface DownloadActions {
    suspend fun pause(id: Long)
    suspend fun resume(id: Long)
    suspend fun retry(id: Long)
    suspend fun cancel(id: Long)
    suspend fun pauseAll()
    suspend fun resumeAll()
    suspend fun updateEngine(): UpdateOutcome
    suspend fun setWifiOnly(on: Boolean)
    suspend fun setWhileCharging(on: Boolean)
}

data class DownloadRow(
    val id: Long,
    val title: String,
    val status: String,
    val state: ItemState,
    val progress: Float?,
    val thumbnail: String?,
    val site: String,
    val errorKind: DownloadErrorKind?,
    val libraryItemId: Long?,
    val isHidden: Boolean,
    // Unmasked site key for the NeedsLogin fix; never rendered.
    val loginSite: String = site,
    /** Redacted technical text for a failed row ("Technical details"); null for hidden rows. */
    val errorDetail: String? = null,
)

data class DownloadsState(
    val inProgress: List<DownloadRow> = emptyList(),
    val attention: List<DownloadRow> = emptyList(),
    val completed: List<DownloadRow> = emptyList(),
    val wifiOnly: Boolean = true,
    val whileCharging: Boolean = false,
    val updatingIds: Set<Long> = emptySet(),
    val storage: StorageStats? = null,
    val bulkAction: BulkAction = BulkAction.PauseAll,
) {
    /** Every row on the list, in list order (In progress, Needs attention, Completed). */
    val rows: List<DownloadRow> get() = inProgress + attention + completed
}

/** The pinned bulk chip: one toggle between pausing and resuming the whole queue. */
enum class BulkAction { PauseAll, ResumeAll }

/**
 * Status of a Queued row. A setting whose condition is known to be unmet right now (Wi-Fi only off Wi-Fi,
 * While charging unplugged) is what holds the work back, so it wins over the stored line; otherwise the
 * stored line ("Waiting" for a slot, a retry note) or plain "Waiting". An unknown condition claims nothing.
 * A stored "Waiting for …" from the worker's start gate is dropped once the condition is met again.
 */
fun queuedStatus(statusLine: String, settings: DownloadSettings, conditions: DeviceConditions): String =
    UnmetRules.of(settings, conditions).waitingLine
        ?: statusLine.takeUnless { it.startsWith(WAITING_FOR) }.orEmpty().ifBlank { "Waiting" }

private const val WAITING_FOR = "Waiting for "

/**
 * "Resume all" only in the all-paused state: something is Paused and nothing is Queued/Running.
 * Any mix keeps "Pause all" (paused rows still resume individually). Failed/Done don't count.
 */
fun bulkAction(states: Collection<TaskState>): BulkAction {
    val active = states.any { it == TaskState.Queued || it == TaskState.Running }
    return if (!active && TaskState.Paused in states) BulkAction.ResumeAll else BulkAction.PauseAll
}

/** TalkBack state of the Pause all / Resume all chip: said only when all are paused ("Pause all" says the rest). */
fun bulkActionStateDescription(action: BulkAction): String? = when (action) {
    BulkAction.ResumeAll -> "All downloads paused"
    BulkAction.PauseAll -> null
}

sealed interface DownloadsEvent {
    /** NeedsLogin fix: open the login screen for this site key; once signed in, task [taskId] is retried. */
    data class OpenLogin(val siteKey: String, val taskId: Long) : DownloadsEvent
    data class OpenPlayer(val itemId: Long) : DownloadsEvent
    data class Message(val text: String) : DownloadsEvent
}

class DownloadsViewModel(
    private val tasks: Flow<List<DownloadTask>>,
    private val settings: Flow<DownloadSettings>,
    videoBytes: Flow<Long>,
    musicBytes: Flow<Long>,
    private val deviceStorage: () -> DeviceStorage?,
    private val actions: DownloadActions,
    /** Deletes the Library item (file, subtitles, resume state; its Done task too); false if the file stayed. */
    private val onDeleteLibraryItem: suspend (itemId: Long) -> Boolean = { true },
    /** Live network/charging state, for "Waiting for Wi-Fi" / "Waiting for charging" on queued rows. */
    conditions: Flow<DeviceConditions> = flowOf(DeviceConditions.Satisfied),
) : ViewModel() {
    private val selection = ItemSelection()
    private val _selectionBusy = MutableStateFlow(false)
    private val updating = MutableStateFlow<Set<Long>>(emptySet())
    private val device = MutableStateFlow<DeviceStorage?>(null)
    private val _detailsId = MutableStateFlow<Long?>(null)
    /** The failed row whose details sheet is open ("tap for details"); null = closed. */
    val detailsId: StateFlow<Long?> = _detailsId
    private val _events = Channel<DownloadsEvent>(Channel.BUFFERED)
    val events: Flow<DownloadsEvent> = _events.receiveAsFlow()

    private val storage = combine(device, videoBytes, musicBytes) { d, v, m ->
        d?.let { StorageStats(it.usedBytes, it.totalBytes, v, m) }
    }

    val state: StateFlow<DownloadsState> = combine(
        tasks.distinctUntilChanged(), combine(settings, conditions, ::Pair), updating, storage,
    ) { all, (s, cond), upd, store ->
        val rows = all.map { toRow(it, s, cond) }
        pruneIfIdsChanged(all)
        DownloadsState(
            inProgress = rows.filter { it.state in IN_PROGRESS },
            attention = rows.filter { it.state == ItemState.Failed },
            completed = rows.filter { it.state == ItemState.Done },
            wifiOnly = s.wifiOnly,
            whileCharging = s.whileChargingOnly,
            updatingIds = upd,
            storage = store,
            bulkAction = bulkAction(all.map { it.state }),
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DownloadsState())

    init {
        refreshStorage()
    }

    /** Task ids on the list, in order, as of the last [state] update. */
    private var listedIds = LongArray(0)

    /**
     * A row that was removed or hidden leaves the selection (it can't be acted on unseen). Progress ticks keep the
     * same ids, so they cost one array compare: no set is built unless the ids changed and something is selected.
     */
    private fun pruneIfIdsChanged(all: List<DownloadTask>) {
        if (all.size == listedIds.size && all.indices.all { all[it].id == listedIds[it] }) return
        listedIds = LongArray(all.size) { all[it].id }
        if (selection.selected.value.isNotEmpty()) selection.prune(listedIds.toHashSet())
    }

    fun refreshStorage() {
        device.value = runCatching { deviceStorage() }.getOrNull()?.let { it }
    }

    // --- Selection (long-press a row) ---

    /** Selected task ids. Rows read only their own `id in selected` (see DownloadsScreen), not this whole set. */
    val selected: StateFlow<Set<Long>> = selection.selected

    /** True while at least one row is selected. */
    val selectionMode: StateFlow<Boolean> = selection.active

    /** A bulk action is running: the action bar is disabled and further actions are ignored. */
    val selectionBusy: StateFlow<Boolean> = _selectionBusy.asStateFlow()

    /**
     * What the selection holds (counts by kind, never titles); null while nothing is selected. Distinct, so a
     * progress tick of a selected download doesn't re-emit it (the selection bars don't recompose).
     */
    val selectionSummary: StateFlow<DownloadSelectionSummary?> =
        combine(state, selection.selected) { s, sel ->
            if (sel.isEmpty()) null else DownloadSelectionSummary.of(s.rows, sel)
        }.distinctUntilChanged().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Long-press on a row: selection mode with it selected. A row that already left the list is ignored. */
    fun startSelection(id: Long) {
        if (id in listedIds) selection.start(id)
    }

    /** Tap on a row while selecting. */
    fun toggleSelection(id: Long) {
        if (id in listedIds || id in selection.selected.value) selection.toggle(id)
    }

    /** Selects every row on the list. */
    fun selectAll() = selection.selectAll(state.value.rows.map { it.id })

    fun clearSelection() = selection.clear()

    /**
     * The selection as it is now, for a confirmation: confirming acts on what the dialog said (this snapshot), not
     * on whatever the rows became while it was open. Null when nothing selected is on the list.
     */
    fun snapshotSelection(): DownloadSelectionSnapshot? {
        val ids = selection.selected.value
        return state.value.rows.filter { it.id in ids }.takeIf { it.isNotEmpty() }?.let(::DownloadSelectionSnapshot)
    }

    /** Cancels the selected downloads still in progress (their partial files go; finished files are untouched). */
    fun cancelSelection() = snapshotSelection()?.let(::cancel)

    /**
     * Cancels the rows that were in progress in [snapshot]. One that has finished (or failed) since is left alone:
     * nothing to cancel any more ("Already finished").
     */
    fun cancel(snapshot: DownloadSelectionSnapshot) = runSelection(snapshot) { rows ->
        val live = liveStates()
        var cancelled = 0
        var finished = 0
        for (row in rows.filter { it.isActive }) {
            ensureActive()
            val now = live[row.id] ?: continue // already gone
            if (now == TaskState.Done || now == TaskState.Failed) {
                finished++
            } else {
                withContext(NonCancellable) { actions.cancel(row.id) }
                cancelled++
            }
        }
        alreadyFinishedMessage(cancelled, finished)
    }

    /** [remove] on the selection as it is now. */
    fun removeSelection(deleteFiles: Boolean) = snapshotSelection()?.let { remove(it, deleteFiles) }

    /**
     * Takes [snapshot]'s rows off the list: rows that were in progress are cancelled (never a file deleted, even
     * if they finished since), the rest removed. With [deleteFiles], the rows the dialog counted as files (finished
     * with a Library item) delete their file first; a row whose file couldn't be deleted stays on the list (no
     * orphan file without a row) and is counted in the message ("Deleted 3 · 1 couldn't be deleted").
     */
    fun remove(snapshot: DownloadSelectionSnapshot, deleteFiles: Boolean) = runSelection(snapshot) { rows ->
        val live = liveStates()
        var deleted = 0
        var failed = 0
        for (row in rows) {
            ensureActive()
            if (row.id !in live) continue // already gone
            withContext(NonCancellable) {
                val itemId = row.libraryItemId
                if (deleteFiles && row.hasFile && itemId != null) {
                    if (onDeleteLibraryItem(itemId)) {
                        actions.cancel(row.id)
                        deleted++
                    } else {
                        failed++
                    }
                } else {
                    actions.cancel(row.id)
                }
            }
        }
        if (deleted + failed > 0) bulkDeleteMessage(deleted, failed) else null
    }

    private suspend fun liveStates(): Map<Long, TaskState> = tasks.first().associate { it.id to it.state }

    /** Retries the selected failed rows a retry can fix. */
    fun retrySelection() = snapshotSelection()?.let { snapshot -> retry(snapshot) }

    private fun retry(snapshot: DownloadSelectionSnapshot) = runSelection(snapshot) { rows ->
        for (row in rows.filter { it.state == ItemState.Failed && ErrorCopy.canRetry(it.errorKind) }) {
            ensureActive()
            withContext(NonCancellable) { actions.retry(row.id) }
        }
        null
    }

    /** "Details" with exactly one failed row selected: its details sheet (and the selection ends). */
    fun showSelectionDetails() {
        val id = selection.selected.value.singleOrNull() ?: return
        if (state.value.attention.none { it.id == id }) return
        selection.clear()
        _detailsId.value = id
    }

    /**
     * Runs [block] on [snapshot]'s rows (in list order) and ends the selection. One bulk action at a time: while
     * one runs, another is ignored. Each row's step runs to completion (NonCancellable); [block]'s message, if any,
     * is shown when it's done.
     */
    private fun runSelection(
        snapshot: DownloadSelectionSnapshot,
        block: suspend CoroutineScope.(List<DownloadRow>) -> String?,
    ) {
        if (_selectionBusy.value) return
        val rows = snapshot.rows
        selection.clear()
        if (rows.isEmpty()) return
        _selectionBusy.value = true
        viewModelScope.launch {
            val message = try {
                block(rows)
            } finally {
                _selectionBusy.value = false
            }
            message?.let { _events.send(DownloadsEvent.Message(it)) }
        }
    }

    // Read the stored value, not state.value: with WhileSubscribed the state may still be the default.
    // The mutex makes a quick double tap read-then-write in order instead of both writing the same value.
    private val settingsLock = Mutex()
    fun toggleWifiOnly() = launch { settingsLock.withLock { actions.setWifiOnly(!settings.first().wifiOnly) } }
    fun toggleWhileCharging() = launch {
        settingsLock.withLock { actions.setWhileCharging(!settings.first().whileChargingOnly) }
    }
    /**
     * The bulk chip: decide from the live task list (not a possibly-default state.value). One bulk
     * operation at a time: a tap while one is running is ignored, so pauseAll/resumeAll never interleave.
     */
    private val bulkLock = Mutex()
    fun toggleAll() {
        if (!bulkLock.tryLock()) return
        viewModelScope.launch {
            try {
                when (bulkAction(tasks.first().map { it.state })) {
                    BulkAction.ResumeAll -> actions.resumeAll()
                    BulkAction.PauseAll -> actions.pauseAll()
                }
            } finally {
                bulkLock.unlock()
            }
        }
    }
    /** The row's trailing action: pause/resume, open the fix for a failure, or play a finished item. */
    fun onRowAction(row: DownloadRow) = launch {
        when (row.state) {
            ItemState.Downloading, ItemState.Queued -> actions.pause(row.id)
            ItemState.Paused -> actions.resume(row.id)
            ItemState.Done -> row.libraryItemId?.let { _events.send(DownloadsEvent.OpenPlayer(it)) }
            ItemState.Failed -> fix(row)
        }
    }

    private suspend fun fix(row: DownloadRow) {
        when (row.errorKind) {
            DownloadErrorKind.NeedsLogin -> _events.send(DownloadsEvent.OpenLogin(row.loginSite, row.id))
            DownloadErrorKind.ExtractorOutdated -> {
                if (row.id in updating.value) return
                updating.value += row.id
                try {
                    val outcome = actions.updateEngine()
                    if (outcome is UpdateOutcome.Failed) _events.send(DownloadsEvent.Message("Couldn't update yt-dlp"))
                    actions.retry(row.id)
                } finally {
                    updating.value -= row.id
                }
            }
            // "Something went wrong — tap for details" etc.: explain first; the sheet offers Try again.
            else -> _detailsId.value = row.id
        }
    }

    /** "Try again" in the details sheet. */
    fun retryFromDetails(id: Long) = launch {
        _detailsId.value = null
        actions.retry(id)
    }

    /** "Remove from Downloads" in the details sheet (for failures Retry can't fix). */
    fun removeFromDetails(id: Long) = launch {
        _detailsId.value = null
        actions.cancel(id)
    }

    fun closeDetails() {
        _detailsId.value = null
    }

    private fun launch(block: suspend () -> Unit) {
        viewModelScope.launch { block() }
    }

    private fun toRow(t: DownloadTask, s: DownloadSettings, cond: DeviceConditions): DownloadRow {
        val state = when (t.state) {
            TaskState.Running -> ItemState.Downloading
            TaskState.Queued -> ItemState.Queued
            TaskState.Paused -> ItemState.Paused
            TaskState.Done -> ItemState.Done
            TaskState.Failed -> ItemState.Failed
        }
        val status = when (t.state) {
            TaskState.Queued -> queuedStatus(t.statusLine, s, cond)
            TaskState.Paused -> t.statusLine.ifBlank { "Paused" }
            TaskState.Running -> t.statusLine.ifBlank { "Starting…" }
            TaskState.Done -> t.statusLine.ifBlank { "Saved to Library" }
            TaskState.Failed -> t.statusLine.ifBlank { "Something went wrong — tap for details" }
        }
        return DownloadRow(
            id = t.id,
            title = if (t.isHidden) HIDDEN_TITLE else t.title,
            status = status,
            state = state,
            progress = t.progress.takeIf { state in IN_PROGRESS },
            thumbnail = if (t.isHidden) null else t.thumbnailUrl,
            site = if (t.isHidden) "" else t.site,
            errorKind = t.errorKind?.let { runCatching { DownloadErrorKind.valueOf(it) }.getOrNull() },
            libraryItemId = t.libraryItemId,
            isHidden = t.isHidden,
            loginSite = t.site,
            errorDetail = if (t.isHidden) null else t.errorDetail,
        )
    }

    private companion object {
        val IN_PROGRESS = setOf(ItemState.Downloading, ItemState.Queued, ItemState.Paused)
    }
}
