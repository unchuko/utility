package app.unchuko.library

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.unchuko.data.entities.LibraryItem
import app.unchuko.data.entities.MediaKind
import app.unchuko.data.settings.LibraryViewMode
import app.unchuko.design.UIcons
import app.unchuko.design.UnchukoTheme
import app.unchuko.design.components.CollapsingLargeTitleScaffold
import app.unchuko.design.motion.UMotion
import app.unchuko.design.motion.containerEnter
import app.unchuko.design.motion.containerExit
import app.unchuko.design.motion.fadeThrough
import app.unchuko.design.motion.gridItemMotion
import app.unchuko.design.motion.listItemMotion
import app.unchuko.design.motion.orSnap
import app.unchuko.design.components.UChip
import app.unchuko.design.components.USearchField
import app.unchuko.design.components.USearchTrailing
import app.unchuko.design.components.USegmented
import app.unchuko.library.selection.BulkDeleteConfirmDialog
import app.unchuko.library.selection.LibrarySelection
import app.unchuko.library.selection.LibrarySelectionActionBar
import app.unchuko.library.selection.LibrarySelectionTopBar
import app.unchuko.library.selection.SelectionBackHandler
import app.unchuko.library.selection.SelectionPlayTarget
import app.unchuko.ui.CircleIconButton
import app.unchuko.ui.containHorizontalScroll
import app.unchuko.ui.LibraryCard
import app.unchuko.ui.LibraryRow
import app.unchuko.ui.LocalBottomInset
import app.unchuko.ui.LocalSnackbar

/**
 * Figma "05 Library". Long-press an item to start selecting (tap then toggles); the selection bars replace the
 * header's top bar and sit above the tab bar. [isCurrentTab] false (swiped to another tab) ends the selection.
 */
@Composable
fun LibraryScreen(
    vm: LibraryViewModel,
    onPlay: (itemId: Long, audioOnly: Boolean) -> Unit,
    onOpenNowPlaying: () -> Unit = {},
    isCurrentTab: Boolean = true,
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbar = LocalSnackbar.current
    val density = LocalDensity.current
    var menuFor by remember { mutableStateOf<LibraryItem?>(null) }
    var confirmDelete by remember { mutableStateOf<LibraryItem?>(null) }
    var confirmBulkDelete by remember { mutableStateOf(false) }
    var actionBarHeight by remember { mutableStateOf(0.dp) }

    val selected by vm.selected.collectAsStateWithLifecycle()
    val selectionMode by vm.selectionMode.collectAsStateWithLifecycle()
    val busy by vm.selectionBusy.collectAsStateWithLifecycle()

    LaunchedEffect(vm) { vm.messages.collect { snackbar.showSnackbar(it) } }
    LaunchedEffect(vm) {
        vm.openPlayer.collect {
            when (it) {
                // Not onPlay(id, true): the Player route would replace the queue with the whole music library.
                SelectionPlayTarget.NowPlaying -> onOpenNowPlaying()
                // The queue already plays this video: the Player route reattaches, no restart.
                is SelectionPlayTarget.Video -> onPlay(it.itemId, false)
            }
        }
    }
    LaunchedEffect(isCurrentTab) { if (!isCurrentTab) vm.clearSelection() }
    // A selection that ended while the confirmation was up (pruned away) must not bring it back next time.
    LaunchedEffect(selectionMode) { if (!selectionMode) confirmBulkDelete = false }
    SelectionBackHandler(enabled = selectionMode && isCurrentTab, onBack = vm::clearSelection)

    val viewModes by vm.viewModes.collectAsStateWithLifecycle()
    val segment = state.segment
    val mode = viewModes?.forSegment(segment)
    // Each segment has its own grid and list state, so each keeps its own position. Toggling grid/list within a
    // segment starts the new view at the old one's first item, so the collapsing title stays in step.
    val grids = listOf(rememberLazyGridState(), rememberLazyGridState())
    val lists = listOf(rememberLazyListState(), rememberLazyListState())
    val grid = grids[segment.coerceIn(0, 1)]
    val list = lists[segment.coerceIn(0, 1)]
    val shownView = mode?.let { ShownView(segment, it) }
    val shown = remember { ShownMode() }
    SideEffect {
        val old = shown.view
        if (shownView != null && old != shownView) {
            if (old != null && old.segment == shownView.segment) {
                carryScrollPosition(stateFor(old.mode, grid, list), stateFor(shownView.mode, grid, list))
            }
            shown.view = shownView
        }
    }
    val onItemClick: (LibraryItem) -> Unit = { item ->
        if (selectionMode) vm.toggleSelection(item.id) else onPlay(item.id, false)
    }
    val onItemLongClick: (LibraryItem) -> Unit = { item ->
        if (selectionMode) vm.toggleSelection(item.id) else vm.startSelection(item.id)
    }
    val reduced = UnchukoTheme.reducedMotion
    // The list's end padding follows the action bar in and out instead of jumping.
    val actionBarSpace by animateDpAsState(
        if (selectionMode) actionBarHeight else 0.dp,
        UMotion.standardTween<Dp>(UMotion.MediumMillis).orSnap(reduced),
        label = "actionBarSpace",
    )
    val bottom = LocalBottomInset.current + 20.dp + actionBarSpace
    // While the bars animate out the selection is already empty: keep showing what they last showed.
    val barState = remember { SelectionBarMemory() }
    if (selectionMode) {
        barState.count = selected.size
        barState.allSelected = LibrarySelection.allSelected(selected, state.items.map { it.id })
    }

    Box(Modifier.fillMaxSize()) {
        CollapsingLargeTitleScaffold(
            title = "Library",
            scrollState = stateFor(mode ?: LibraryViewMode.Grid, grid, list),
            // The selection top bar covers the header's bar: TalkBack must not reach the title underneath too.
            topBarCovered = selectionMode,
            trailing = {
                when {
                    selectionMode -> Unit // covered by the selection top bar
                    mode == LibraryViewMode.Grid ->
                        CircleIconButton(UIcons.ListView, contentDescription = "Show as list") { vm.toggleViewMode(segment) }
                    mode == LibraryViewMode.List ->
                        CircleIconButton(UIcons.Grid, contentDescription = "Show as grid") { vm.toggleViewMode(segment) }
                    else -> Unit // not read yet: nothing to toggle
                }
            },
            pinned = {
                USearchField(
                    value = state.query,
                    onValueChange = vm::setQuery,
                    placeholder = "Search",
                    leadingIcon = UIcons.Search,
                    trailing = USearchTrailing.Clear,
                )
                USegmented(
                    options = listOf("Videos", "Music"),
                    selectedIndex = state.segment,
                    onSelect = vm::selectSegment,
                )
            },
        ) {
            // Videos ↔ Music fades through (its chips and items change). Each shown segment keeps its own items and
            // scroll state, so the one fading out never shows the other segment's items (or clamps its position).
            // Grid ↔ list swaps in place: only the items fade in, the filter chips and count line stay still.
            AnimatedContent(
                targetState = LibraryContent(shownView, state.items),
                contentKey = { it.view?.segment },
                transitionSpec = { fadeThrough(reduced) },
                label = "libraryView",
            ) { content ->
            val view = content.view
            val items = content.items
            val viewGrid = grids[(view?.segment ?: segment).coerceIn(0, 1)]
            val viewList = lists[(view?.segment ?: segment).coerceIn(0, 1)]
            val itemsFade = rememberModeSwitchFade(view?.mode, reduced)
            when (view?.mode) {
                LibraryViewMode.Grid -> BoxWithConstraints(Modifier.fillMaxSize()) {
                    val gap = 14.dp
                    val cell = (maxWidth - 32.dp - gap) / 2
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(2),
                        state = viewGrid,
                        modifier = Modifier.fillMaxSize().testTag(LIBRARY_ITEMS_TAG),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = bottom),
                        horizontalArrangement = Arrangement.spacedBy(gap),
                        verticalArrangement = Arrangement.spacedBy(gap),
                    ) {
                        item(span = { GridItemSpan(maxLineSpan) }, key = HEADER_KEY, contentType = HEADER_KEY) {
                            LibraryHeader(state, vm)
                        }
                        gridItems(items, key = { it.id }, contentType = { ITEM_TYPE }) { item ->
                            LibraryCard(
                                item = item,
                                width = cell,
                                modifier = gridItemMotion(reduced).then(itemsFade),
                                onClick = { onItemClick(item) },
                                onLongClick = { onItemLongClick(item) },
                                selectionMode = selectionMode,
                                selected = item.id in selected,
                                onLongClickLabel = "Select",
                                onClickLabel = "Play",
                            )
                        }
                    }
                }
                LibraryViewMode.List -> LazyColumn(
                    state = viewList,
                    modifier = Modifier.fillMaxSize().testTag(LIBRARY_ITEMS_TAG),
                    contentPadding = PaddingValues(top = 8.dp, bottom = bottom),
                ) {
                    item(key = HEADER_KEY, contentType = HEADER_KEY) {
                        // Same width as in the grid (so the same height), and the grid's 14dp gap with the rows' 8dp.
                        LibraryHeader(state, vm, Modifier.padding(start = 16.dp, end = 16.dp, bottom = 6.dp))
                    }
                    items(items, key = { it.id }, contentType = { ITEM_TYPE }) { item ->
                        LibraryRow(
                            item = item,
                            modifier = listItemMotion(reduced).then(itemsFade),
                            onClick = { onItemClick(item) },
                            onLongClick = { onItemLongClick(item) },
                            selectionMode = selectionMode,
                            selected = item.id in selected,
                            onLongClickLabel = "Select",
                            onClickLabel = "Play",
                        )
                    }
                }
                null -> Unit // the setting loads in a moment; no default-layout flash
            }
            }
        }

        // The bars stay on screen while they animate out; by then the selection has ended, so taps do nothing.
        fun whileSelecting(action: () -> Unit): () -> Unit = { if (vm.selectionMode.value) action() }
        AnimatedVisibility(
            visible = selectionMode,
            enter = containerEnter(expandFrom = Alignment.Top, reduced = reduced),
            exit = containerExit(shrinkTowards = Alignment.Top, reduced = reduced),
            modifier = Modifier.align(Alignment.TopCenter).windowInsetsPadding(WindowInsets.statusBars),
        ) {
            LibrarySelectionTopBar(
                count = barState.count,
                allSelected = barState.allSelected,
                onSelectAll = whileSelecting(vm::selectAll),
                onClear = whileSelecting(vm::clearSelection),
                modifier = Modifier.pointerInput(Unit) {}, // keeps taps off the header bar underneath
            )
        }
        AnimatedVisibility(
            visible = selectionMode,
            enter = containerEnter(expandFrom = Alignment.Bottom, reduced = reduced),
            exit = containerExit(shrinkTowards = Alignment.Bottom, reduced = reduced),
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = LocalBottomInset.current),
        ) {
            // Exactly one selected: "More" opens the old long-press menu for it.
            val single = selected.singleOrNull()?.let { id -> state.items.firstOrNull { it.id == id } }
            LibrarySelectionActionBar(
                onPlay = whileSelecting(vm::playSelection),
                onQueue = whileSelecting(vm::addSelectionToQueue),
                onHide = whileSelecting(vm::hideSelection),
                onDelete = whileSelecting { confirmBulkDelete = true },
                enabled = !busy,
                onMore = single?.let { item -> whileSelecting { menuFor = item } },
                modifier = Modifier.onSizeChanged { actionBarHeight = with(density) { it.height.toDp() } },
            )
        }
    }

    menuFor?.let { item ->
        // Opened from "More": picking an entry ends the selection; dismissing the menu keeps it.
        fun pick(action: () -> Unit) {
            vm.clearSelection()
            action()
        }
        LibraryItemMenu(
            item = item,
            onDismiss = { menuFor = null },
            onPlay = { pick { onPlay(item.id, false) } },
            onPlayAudio = { pick { onPlay(item.id, true) } },
            onHide = { pick { vm.hide(item) } },
            onDelete = { pick { confirmDelete = item } },
            onShare = { pick { shareFile(context, item) } },
        )
    }

    if (confirmBulkDelete && selectionMode) {
        BulkDeleteConfirmDialog(
            count = selected.size,
            kind = if (segment == 1) MediaKind.Audio else MediaKind.Video,
            onCancel = { confirmBulkDelete = false },
            onDelete = {
                confirmBulkDelete = false
                vm.deleteSelection()
            },
        )
    }

    confirmDelete?.let { item ->
        DeleteConfirmDialog(
            title = item.title,
            onCancel = { confirmDelete = null },
            onDelete = {
                confirmDelete = null
                vm.delete(item)
            },
        )
    }
}

private const val HEADER_KEY = "header"
private const val ITEM_TYPE = "item"

/** Test tag of the items grid or list. */
internal const val LIBRARY_ITEMS_TAG = "library_items"

/** A segment shown in a grid/list mode. */
private data class ShownView(val segment: Int, val mode: LibraryViewMode)

/** What one fade-through page of the library shows: the view and that view's items. */
private data class LibraryContent(val view: ShownView?, val items: List<LibraryItem>)

/** The view the screen last showed (plain holder: written only in a SideEffect, after a composition applied). */
private class ShownMode(var view: ShownView? = null)

private class LastMode(var mode: LibraryViewMode? = null)

/**
 * Item alpha for a grid ↔ list switch: the new view's items fade in (fade-through "in" timing) while the header
 * row (chips, count) is untouched. The first view shown, and reduced motion, show the items at once.
 */
@Composable
private fun rememberModeSwitchFade(mode: LibraryViewMode?, reduced: Boolean): Modifier {
    val last = remember { LastMode() }
    // Decided during composition, so the new view's first frame already starts transparent (no one-frame flash).
    val switched = !reduced && last.mode != null && mode != null && last.mode != mode
    val alpha = remember(mode) { Animatable(if (switched) 0f else 1f) }
    SideEffect { if (mode != null) last.mode = mode }
    LaunchedEffect(alpha) {
        if (alpha.value < 1f) {
            alpha.animateTo(1f, tween(UMotion.FadeThroughInMillis, easing = UMotion.EmphasizedDecelerate))
        }
    }
    return Modifier.graphicsLayer { this.alpha = alpha.value }
}

private fun stateFor(mode: LibraryViewMode, grid: LazyGridState, list: LazyListState): ScrollableState =
    if (mode == LibraryViewMode.Grid) grid else list

/** Starts [to] at [from]'s first visible item; the shared header (item 0) keeps its exact offset too. */
private fun carryScrollPosition(from: ScrollableState, to: ScrollableState) {
    val (index, offset) = when (from) {
        is LazyGridState -> from.firstVisibleItemIndex to from.firstVisibleItemScrollOffset
        is LazyListState -> from.firstVisibleItemIndex to from.firstVisibleItemScrollOffset
        else -> return
    }
    val keptOffset = if (index == 0) offset else 0
    when (to) {
        is LazyGridState -> to.requestScrollToItem(index, keptOffset)
        is LazyListState -> to.requestScrollToItem(index, keptOffset)
    }
}

/** Site chips, the count line and the import banner above the items (both layouts). */
@Composable
private fun LibraryHeader(state: LibraryState, vm: LibraryViewModel, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(20.dp)) {
        LazyRow(
            modifier = Modifier.containHorizontalScroll(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(state.folders, key = { it.siteKey ?: "" }) { folder ->
                UChip(
                    label = folder.label,
                    selected = folder.siteKey == state.selectedSite,
                    onClick = { vm.selectSite(folder.siteKey) },
                )
            }
        }
        Text(state.countLine, style = UnchukoTheme.type.footnote, color = UnchukoTheme.colors.label2)
        ImportBanner(if (state.segment == 1) MediaKind.Audio else MediaKind.Video)
    }
}

/** Ruling R20: confirm before deleting a file from the phone. */
@Composable
private fun DeleteConfirmDialog(title: String, onCancel: () -> Unit, onDelete: () -> Unit) {
    val colors = UnchukoTheme.colors
    AlertDialog(
        onDismissRequest = onCancel,
        containerColor = colors.surface,
        title = { Text("Delete \"$title\"?", style = UnchukoTheme.type.headline, color = colors.label) },
        text = { Text("This removes the file from your phone.", style = UnchukoTheme.type.subhead, color = colors.label2) },
        confirmButton = {
            TextButton(onClick = onDelete) {
                Text("Delete", style = UnchukoTheme.type.headline, color = colors.danger)
            }
        },
        dismissButton = {
            TextButton(onClick = onCancel) {
                Text("Cancel", style = UnchukoTheme.type.body, color = colors.accent)
            }
        },
    )
}

/** What the selection bars last showed, so they keep it while animating out. Written during composition only. */
private class SelectionBarMemory {
    var count = 0
    var allSelected = false
}
