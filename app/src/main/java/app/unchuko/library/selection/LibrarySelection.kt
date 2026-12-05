package app.unchuko.library.selection

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Bulk-selection state of the Library grid/list: a set of selected item ids. Selection mode is simply "the set
 * is not empty", so removing the last item (toggle, prune, Deselect all) leaves selection mode. Pure: no scope,
 * no Android; [LibraryViewModel][app.unchuko.library.LibraryViewModel] owns one and feeds it the visible ids.
 */
class LibrarySelection {
    private val _selected = MutableStateFlow<Set<Long>>(emptySet())
    private val _active = MutableStateFlow(false)

    /** Selected item ids (insertion order; on-screen order comes from the visible list, not from this set). */
    val selected: StateFlow<Set<Long>> = _selected.asStateFlow()

    /** True while at least one item is selected. */
    val active: StateFlow<Boolean> = _active.asStateFlow()

    /** Long-press: enters selection mode with [id] selected (keeps any existing selection). */
    fun start(id: Long) = set(_selected.value + id)

    /** Tap in selection mode: adds or removes [id]. */
    fun toggle(id: Long) = set(if (id in _selected.value) _selected.value - id else _selected.value + id)

    /** Selects exactly the [visible] ids (the current segment, folder and search). */
    fun selectAll(visible: List<Long>) = set(visible.toSet())

    fun clear() = set(emptySet())

    /** Drops selected ids that are no longer [visible] (filter, search, or the items were deleted/hidden). */
    fun prune(visible: Collection<Long>) {
        val current = _selected.value
        if (current.isEmpty()) return
        val keep = visible as? Set<Long> ?: visible.toSet()
        if (keep.containsAll(current)) return
        set(current.filterTo(LinkedHashSet()) { it in keep })
    }

    private fun set(ids: Set<Long>) {
        _selected.value = ids
        _active.value = ids.isNotEmpty()
    }

    companion object {
        /** True when every one of [visible] is selected (and there is at least one): show "Deselect all". */
        fun allSelected(selected: Set<Long>, visible: List<Long>): Boolean =
            visible.isNotEmpty() && selected.containsAll(visible)
    }
}
