package app.unchuko.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.unchuko.data.entities.LibraryItem
import app.unchuko.data.settings.LockSettings
import app.unchuko.lock.isActive
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

sealed interface HiddenAccess {
    data object Loading : HiddenAccess
    /** App lock is off: hidden items are never listed ("Turn on App lock to view hidden items"). */
    data object LockOff : HiddenAccess
    /** Lock is on: confirm with PIN / fingerprint first (every visit). */
    data object NeedsUnlock : HiddenAccess
    data class Unlocked(val items: List<LibraryItem>) : HiddenAccess
}

/**
 * Hidden items list. Requires the app lock to be on AND an unlock on this screen; the hidden rows are only
 * subscribed to once unlocked. Turning the lock off (elsewhere) drops the unlock.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class HiddenItemsViewModel(
    lock: Flow<LockSettings>,
    private val hidden: Flow<List<LibraryItem>>,
    private val unhide: suspend (LibraryItem) -> Unit,
) : ViewModel() {
    private val unlocked = MutableStateFlow(false)
    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages: Flow<String> = _messages.receiveAsFlow()

    private val lockActive = lock.map { it.isActive }.distinctUntilChanged()
        .onEach { active -> if (!active) unlocked.value = false }

    val access: StateFlow<HiddenAccess> = combine(lockActive, unlocked) { active, ok -> active to ok }
        .flatMapLatest { (active, ok) ->
            when {
                !active -> flowOf(HiddenAccess.LockOff)
                !ok -> flowOf(HiddenAccess.NeedsUnlock)
                else -> hidden.map { HiddenAccess.Unlocked(it) }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HiddenAccess.Loading)

    /** Called after a successful PIN / biometric confirmation; ignored while the lock is off. */
    fun onUnlocked() {
        if (access.value == HiddenAccess.NeedsUnlock) unlocked.value = true
    }

    private val inFlight = mutableSetOf<Long>() // Main-thread only

    /** Ignores repeat taps while the same item is still being unhidden. */
    fun unhide(item: LibraryItem) {
        if (!inFlight.add(item.id)) return
        viewModelScope.launch {
            try {
                unhide.invoke(item)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _messages.send("Couldn't unhide this item")
            } finally {
                inFlight.remove(item.id)
            }
        }
    }
}

/** File side of unhide (HiddenStore in production). */
interface UnhideFiles {
    /** Copies the private file into the shared library; returns its new URI. The private file is untouched. */
    suspend fun publishCopy(item: LibraryItem): String
    suspend fun deletePublished(uri: String)
    suspend fun deletePrivate(item: LibraryItem)
}

/**
 * Unhide without ever losing the file: publish a copy → update the row → only then delete the private
 * copy. If the row update fails, the published copy is removed again and the private file stays.
 */
class ItemUnhider(private val files: UnhideFiles, private val update: suspend (LibraryItem) -> Unit) {
    suspend fun unhide(item: LibraryItem) {
        val uri = files.publishCopy(item) // throws → nothing changed
        try {
            // Same rule as the publisher: a Video-kind .m4a saved before 1.1.2 lands in Music, so the row follows.
            val kind = app.unchuko.download.LibraryMapping.collectionKind(java.io.File(item.contentUri), item.kind)
            update(item.copy(contentUri = uri, isHidden = false, kind = kind))
        } catch (e: CancellationException) {
            withContext(NonCancellable) { files.deletePublished(uri) }
            throw e
        } catch (e: Exception) {
            files.deletePublished(uri)
            throw e
        }
        // The row points at the shared copy now; a leftover private file is harmless (best effort).
        try {
            files.deletePrivate(item)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Unit
        }
    }
}
