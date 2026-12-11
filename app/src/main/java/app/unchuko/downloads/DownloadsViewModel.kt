package app.unchuko.downloads

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.unchuko.data.entities.DownloadTask
import app.unchuko.data.entities.TaskState
import app.unchuko.data.settings.DownloadSettings
import app.unchuko.design.components.ItemState
import app.unchuko.download.DeviceConditions
import app.unchuko.download.UnmetRules
import app.unchuko.engine.DownloadErrorKind
import app.unchuko.engine.UpdateOutcome
import app.unchuko.player.HIDDEN_TITLE
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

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
    val editing: Boolean = false,
    val updatingIds: Set<Long> = emptySet(),
    val storage: StorageStats? = null,
    val bulkAction: BulkAction = BulkAction.PauseAll,
)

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
    private val onDeleteLibraryItem: suspend (itemId: Long) -> Unit = {},
    /** Live network/charging state, for "Waiting for Wi-Fi" / "Waiting for charging" on queued rows. */
    conditions: Flow<DeviceConditions> = flowOf(DeviceConditions.Satisfied),
) : ViewModel() {
    private val editing = MutableStateFlow(false)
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
        tasks.distinctUntilChanged(), combine(settings, conditions, ::Pair), editing, updating, storage,
    ) { all, (s, cond), edit, upd, store ->
        val rows = all.map { toRow(it, s, cond) }
        DownloadsState(
            inProgress = rows.filter { it.state in IN_PROGRESS },
            attention = rows.filter { it.state == ItemState.Failed },
            completed = rows.filter { it.state == ItemState.Done },
            wifiOnly = s.wifiOnly,
            whileCharging = s.whileChargingOnly,
            editing = edit,
            updatingIds = upd,
            storage = store,
            bulkAction = bulkAction(all.map { it.state }),
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DownloadsState())

    init {
        refreshStorage()
    }

    fun refreshStorage() {
        device.value = runCatching { deviceStorage() }.getOrNull()?.let { it }
    }

    fun toggleEditing() {
        editing.value = !editing.value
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
    fun remove(id: Long) = launch { actions.cancel(id) }

    /** Remove from Downloads AND delete the library item (file + subtitles + resume state). */
    fun removeWithDelete(downloadId: Long, libraryItemId: Long) = launch {
        actions.cancel(downloadId)
        onDeleteLibraryItem(libraryItemId)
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

    /** Long-press on a failed row: the details sheet for any kind (sign-in / update rows included). */
    fun showDetails(id: Long) {
        _detailsId.value = id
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
