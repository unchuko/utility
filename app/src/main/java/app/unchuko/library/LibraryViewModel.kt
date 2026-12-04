package app.unchuko.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.unchuko.data.dao.LibraryDao
import app.unchuko.data.entities.LibraryItem
import app.unchuko.data.entities.MediaKind
import app.unchuko.engine.siteDisplayName
import app.unchuko.ui.displaySize
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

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
    /** Called after an item is hidden or deleted (drops its Done row from Downloads). */
    private val onRemoved: suspend (itemId: Long) -> Unit = {},
) : ViewModel() {
    private data class Filter(val segment: Int = 0, val site: String? = null, val query: String = "")

    private val filter = MutableStateFlow(Filter())
    private val _messages = Channel<String>(Channel.BUFFERED)

    /** One-off snackbar messages. */
    val messages: Flow<String> = _messages.receiveAsFlow()

    val state: StateFlow<LibraryState> = filter.flatMapLatest { f ->
        val kind = kindOf(f.segment)
        combine(
            dao.observeVisible(kind, null, null),
            dao.observeVisible(kind, f.site, f.query.trim().ifEmpty { null }),
        ) { allOfKind, shown ->
            val folders = listOf(LibraryState.ALL) + allOfKind.map { it.site }.distinct()
                .map { Folder(it, siteDisplayName(it)) }
                .sortedBy { it.label.lowercase() }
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

    fun selectSegment(index: Int) {
        // Sites differ per kind, so the folder selection resets.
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
            try {
                dao.update(files.hide(item))
                onRemoved(item.id)
            } catch (e: SecurityException) {
                // We no longer own the MediaStore row (e.g. after a reinstall).
                _messages.send("Couldn't hide this file")
            } catch (e: java.io.IOException) {
                _messages.send("Couldn't hide this file")
            }
        }
    }

    fun delete(item: LibraryItem) {
        viewModelScope.launch {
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
            // The row only goes once the file is gone, so the library never loses track of a file.
            if (deleted) {
                dao.delete(item.id)
                onRemoved(item.id)
            } else _messages.send("Couldn't delete this file")
        }
    }

    private fun kindOf(segment: Int) = if (segment == 1) MediaKind.Audio else MediaKind.Video

    private fun countLine(items: List<LibraryItem>, kind: MediaKind): String {
        val n = items.size
        val noun = when (kind) {
            MediaKind.Video -> if (n == 1) "video" else "videos"
            MediaKind.Audio -> if (n == 1) "song" else "songs"
        }
        return "$n $noun · ${displaySize(items.sumOf { it.sizeBytes })} · sorted by Recently added"
    }
}
