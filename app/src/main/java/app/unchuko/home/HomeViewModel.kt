package app.unchuko.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.unchuko.data.dao.LibraryDao
import app.unchuko.data.dao.distinctIgnoringResume
import app.unchuko.data.entities.LibraryItem
import app.unchuko.engine.extractFirstUrl
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update

data class HomeState(
    val loaded: Boolean = false,
    val continueWatching: List<LibraryItem> = emptyList(),
    val recentlyAdded: List<LibraryItem> = emptyList(),
    val query: String = "",
    val results: List<LibraryItem> = emptyList(),
    val clipboardUrl: String? = null,
) {
    val libraryEmpty: Boolean get() = loaded && recentlyAdded.isEmpty()
}

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModel(
    dao: LibraryDao,
    private val clipboard: ClipboardWatcher,
) : ViewModel() {
    private val query = MutableStateFlow("")
    private val clipboardUrl = MutableStateFlow<String?>(null)

    private val results = query.flatMapLatest { q ->
        if (q.isBlank()) flowOf(emptyList()) else dao.observeVisible(null, null, q.trim()).distinctIgnoringResume()
    }

    // Each row reads only its own LIMIT query, and none redraws for a resume-position save (every few seconds
    // during playback). "Continue watching" still changes when an item starts or finishes (position 0 or not).
    val state: StateFlow<HomeState> = combine(
        dao.observeContinueWatching(SECTION_LIMIT).distinctIgnoringResume(),
        dao.observeRecent(SECTION_LIMIT).distinctIgnoringResume(),
        query,
        results,
        clipboardUrl,
    ) { started, recent, q, found, clip ->
        HomeState(
            loaded = true,
            continueWatching = started,
            recentlyAdded = recent,
            query = q,
            results = found,
            clipboardUrl = clip,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeState())

    private var checkedResume: Int? = null

    /**
     * Shows the banner for a newly copied URL. Call on ON_RESUME once the window has focus, passing the
     * activity's resume count: a given resume is checked at most once, so Home re-entering composition
     * does not touch the clipboard again.
     */
    fun checkClipboard(resumeGeneration: Int? = null) {
        if (resumeGeneration != null) {
            if (resumeGeneration == checkedResume) return
            checkedResume = resumeGeneration
        }
        clipboard.candidate(resumeGeneration)?.let { clipboardUrl.value = it }
    }

    fun dismissClipboard() {
        clipboardUrl.value?.let(clipboard::dismiss)
        clipboardUrl.value = null
    }

    /** A URL is being opened in the format sheet: never offer it from the clipboard again. */
    fun onOpened(url: String) {
        clipboard.markOpened(url)
        if (clipboardUrl.value == url) clipboardUrl.value = null
    }

    /**
     * Search-field input. A *pasted* URL (the text grew by more than one character at once) is returned so
     * the caller opens the sheet, and the field is cleared. Anything else, including a URL being typed
     * character by character, becomes the query; the screen then offers a "Get" button for it.
     */
    fun onQueryChange(text: String): String? {
        val previous = query.value
        val url = extractFirstUrl(text)
        if (url != null && text.length - previous.length > 1) {
            query.value = ""
            return url
        }
        query.update { text }
        return null
    }

    fun clearQuery() {
        query.value = ""
    }

    private companion object {
        const val SECTION_LIMIT = 20
    }
}
