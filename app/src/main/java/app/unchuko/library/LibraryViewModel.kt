package app.unchuko.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.unchuko.data.dao.LibraryDao
import app.unchuko.data.dao.distinctIgnoringResume
import app.unchuko.data.entities.LibraryItem
import app.unchuko.data.entities.MediaKind
import app.unchuko.data.settings.LibraryViewModes
import app.unchuko.engine.siteDisplayName
import app.unchuko.library.selection.ALREADY_QUEUED_MESSAGE
import app.unchuko.library.selection.LibraryPlayback
import app.unchuko.library.selection.MIXED_QUEUE_MESSAGE
import app.unchuko.library.selection.LibrarySelection
import app.unchuko.library.selection.SelectionPlayTarget
import app.unchuko.library.selection.bulkDeleteMessage
import app.unchuko.library.selection.bulkHideMessage
import app.unchuko.library.selection.queuedMessage
import app.unchuko.library.selection.selectionPlayTarget
import app.unchuko.player.QueueAddResult
import app.unchuko.ui.displaySize
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** File-side effects of the library long-press menu. */
interface LibraryFileOps {
    /** Moves the file to private storage; returns the updated row. May throw SecurityException. */
    suspend fun hide(item: LibraryItem): LibraryItem

    /**
     * Deletes the media file; returns normally only when the file is gone. Throws SecurityException,
     * IllegalArgumentException, IllegalStateException or IOException otherwise.
     */
    suspend fun deleteFile(item: LibraryItem)
}

/** A smart folder chip; [siteKey] null = "All". */
data class Folder(val siteKey: String?, val label: String)

data class LibraryState(
    val segment: Int = 0,
    val folders: List<Folder> = listOf(ALL),
    val selectedSite: String? = null,
    val query: String = "",
    val items: List<LibraryItem> = emptyList(),
    val countLine: String = "",
) {
    companion object {
        val ALL = Folder(null, "All")
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class LibraryViewModel(
    private val dao: LibraryDao,
    private val files: LibraryFileOps,
    /** Persists a hidden item (in the app: library row + its Download tasks in one transaction). */
    private val saveHidden: suspend (LibraryItem) -> Unit = { dao.update(it) },
    /** Called after an item is deleted (drops its Done row from Downloads). */
    private val onDeleted: suspend (itemId: Long) -> Unit = {},
    /** The player for the bulk Play / Add to queue actions; null makes those two no-ops. */
    private val playback: LibraryPlayback? = null,
    /** Persisted grid/list mode per segment (in the app: [app.unchuko.data.settings.SettingsStore]). */
    viewModes: Flow<LibraryViewModes> = flowOf(LibraryViewModes()),
    private val saveViewModes: suspend ((LibraryViewModes) -> LibraryViewModes) -> Unit = {},
) : ViewModel() {
    private data class Filter(val segment: Int = 0, val site: String? = null, val query: String = "")

    private val filter = MutableStateFlow(Filter())
    private val _messages = Channel<String>(Channel.BUFFERED)
    private val selection = LibrarySelection()
    private val _selectionBusy = MutableStateFlow(false)
    private val _openPlayer = Channel<SelectionPlayTarget>(Channel.BUFFERED)

    /** One-off snackbar messages. */
    val messages: Flow<String> = _messages.receiveAsFlow()

    /** Selected item ids; always a subset of the visible [state] items (pruned on every list change). */
    val selected: StateFlow<Set<Long>> = selection.selected

    /** True while at least one item is selected. */
    val selectionMode: StateFlow<Boolean> = selection.active

    /** True while a bulk Hide/Delete runs; the action bar is disabled meanwhile. */
    val selectionBusy: StateFlow<Boolean> = _selectionBusy.asStateFlow()

    /** One-off: "Play" started the selection queue, open this player screen. */
    val openPlayer: Flow<SelectionPlayTarget> = _openPlayer.receiveAsFlow()

    /** The latest rows of the shown list, including resume positions [state] skips re-emitting for. */
    @Volatile
    private var latestShown: Map<Long, LibraryItem> = emptyMap()

    /** [item] as last read from the database (its resume position may be newer than the one in [state]). */
    private fun current(item: LibraryItem): LibraryItem = latestShown[item.id] ?: item

    val state: StateFlow<LibraryState> = filter.flatMapLatest { f ->
        val kind = kindOf(f.segment)
        combine(
            dao.observeSites(kind).distinctUntilChanged(),
            // The grid doesn't show resume positions: skip the re-emission each playback position save causes,
            // but keep the newest rows for actions that write or play them (see [current]).
            dao.observeVisible(kind, f.site, f.query.trim().ifEmpty { null })
                .onEach { rows -> latestShown = rows.associateBy { it.id } }
                .distinctIgnoringResume(),
        ) { sites, shown ->
            val folders = listOf(LibraryState.ALL) + sites
                .map { Folder(it, siteDisplayName(it)) }
                .sortedWith(compareBy({ it.label.lowercase() }, { it.siteKey }))
            // A folder, search or deletion that hides selected items drops them from the selection.
            selection.prune(shown.mapTo(HashSet()) { it.id })
            LibraryState(
                segment = f.segment,
                folders = folders,
                selectedSite = f.site,
                query = f.query,
                items = shown,
                countLine = countLine(shown, kind),
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LibraryState())

    /**
     * Grid or list per segment; the screen shows `forSegment(state.segment)`. Null until the setting is read, so
     * the screen doesn't flash the default layout (or reset a restored scroll position) before the real one.
     */
    val viewModes: StateFlow<LibraryViewModes?> =
        viewModes.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /**
     * Switches [segment] between grid and list; the other segment keeps its mode. The screen passes the segment
     * it shows (`state.segment`), which can lag a segment tap until the list re-emits.
     */
    fun toggleViewMode(segment: Int) {
        viewModelScope.launch { saveViewModes { it.with(segment, it.forSegment(segment).toggled()) } }
    }

    fun selectSegment(index: Int) {
        // Sites differ per kind, so the selected site must be cleared when switching segments.
        if (index != filter.value.segment) selection.clear()
        filter.value = filter.value.copy(segment = index, site = null)
    }

    fun selectSite(siteKey: String?) {
        filter.value = filter.value.copy(site = siteKey)
    }

    fun setQuery(query: String) {
        filter.value = filter.value.copy(query = query)
    }

    fun hide(item: LibraryItem) {
        viewModelScope.launch {
            if (!hideOne(item)) _messages.send("Couldn't hide this file")
        }
    }

    fun delete(item: LibraryItem) {
        viewModelScope.launch {
            if (!deleteOne(item)) _messages.send("Couldn't delete this file")
        }
    }

    // --- Bulk selection ---

    /** Long-press on an item: enters selection mode with it selected. */
    fun startSelection(id: Long) = selection.start(id)

    /** Tap on an item in selection mode. */
    fun toggleSelection(id: Long) = selection.toggle(id)

    /** Selects every visible item of the current segment, folder and search. */
    fun selectAll() = selection.selectAll(state.value.items.map { it.id })

    /** Cancel, Deselect all, or back. */
    fun clearSelection() = selection.clear()

    /** Plays the selection as one queue, in on-screen order, then asks the UI to open the player ([openPlayer]). */
    fun playSelection() {
        val player = playback ?: return
        val items = takeSelection()
        val target = selectionPlayTarget(items) ?: return
        player.playQueue(items)
        _openPlayer.trySend(target)
    }

    /** Appends the selection to the current queue; with nothing playing it plays the selection instead. */
    fun addSelectionToQueue() {
        val player = playback ?: return
        val items = takeSelection()
        val target = selectionPlayTarget(items) ?: return
        when (val result = player.addToQueue(items)) {
            is QueueAddResult.Added -> _messages.trySend(queuedMessage(result.count))
            QueueAddResult.AlreadyQueued -> _messages.trySend(ALREADY_QUEUED_MESSAGE)
            QueueAddResult.MixedKinds -> _messages.trySend(MIXED_QUEUE_MESSAGE)
            QueueAddResult.NothingLoaded -> {
                player.playQueue(items)
                _openPlayer.trySend(target)
            }
        }
    }

    /** Hides each selected item (same path as single Hide), then reports e.g. "Hid 4 · 1 couldn't be hidden". */
    fun hideSelection() = runBulk(::hideOne, ::bulkHideMessage)

    /** Deletes each selected item (shared [deleteLibraryItem]), then reports "Deleted 5 · 1 couldn't be deleted". */
    fun deleteSelection() = runBulk(::deleteOne, ::bulkDeleteMessage)

    /** The selected items in on-screen order; clears the selection (every action ends selection mode). */
    private fun takeSelection(): List<LibraryItem> {
        val ids = selection.selected.value
        val items = state.value.items.filter { it.id in ids }.map(::current)
        selection.clear()
        return items
    }

    /**
     * Runs [op] on each selected item, one after another, off the UI thread's critical path (the ops switch to
     * IO themselves). Each item runs to completion even if the scope is cancelled (file first, then its row: a
     * half-done item would leave a row without a file); cancellation stops before the next item.
     */
    private fun runBulk(op: suspend (LibraryItem) -> Boolean, message: (done: Int, failed: Int) -> String) {
        if (_selectionBusy.value) return
        val items = takeSelection()
        if (items.isEmpty()) return
        _selectionBusy.value = true
        viewModelScope.launch {
            var done = 0
            var failed = 0
            try {
                for (item in items) {
                    ensureActive()
                    if (withContext(NonCancellable) { op(item) }) done++ else failed++
                }
            } finally {
                _selectionBusy.value = false
            }
            _messages.send(message(done, failed))
        }
    }

    /**
     * Hides [item]; false on any failure (the copy was rolled back). A hidden item also leaves the play queue,
     * so its title and artwork stop showing in the notification, mini player and Now Playing.
     */
    private suspend fun hideOne(item: LibraryItem): Boolean {
        try {
            saveHidden(files.hide(current(item)))
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            // Not our MediaStore row any more, a provider that can't delete, I/O, …: the copy was rolled back.
            return false
        }
        playback?.removeFromQueue(setOf(item.id))
        return true
    }

    /** Deletes [item] (shared [deleteLibraryItem]); a deleted item also leaves the play queue. */
    private suspend fun deleteOne(item: LibraryItem): Boolean {
        val deleted = deleteLibraryItem(item, dao, files, onDeleted)
        if (deleted) playback?.removeFromQueue(setOf(item.id))
        return deleted
    }

    private fun kindOf(segment: Int) = if (segment == 1) MediaKind.Audio else MediaKind.Video

    private fun countLine(items: List<LibraryItem>, kind: MediaKind): String {
        val n = items.size
        val noun = when (kind) {
            MediaKind.Video -> if (n == 1) "video" else "videos"
            MediaKind.Audio -> if (n == 1) "song" else "songs"
        }
        val size = displaySize(items.sumOf { it.sizeBytes })
        return "$n $noun · $size · sorted by Recently added"
    }
}
