package app.unchuko.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.unchuko.data.entities.LibraryItem
import app.unchuko.data.settings.LibraryViewMode
import app.unchuko.design.UIcons
import app.unchuko.design.UnchukoTheme
import app.unchuko.design.components.CollapsingLargeTitleScaffold
import app.unchuko.design.components.UChip
import app.unchuko.design.components.USearchField
import app.unchuko.design.components.USearchTrailing
import app.unchuko.design.components.USegmented
import app.unchuko.ui.CircleIconButton
import app.unchuko.ui.containHorizontalScroll
import app.unchuko.ui.LibraryCard
import app.unchuko.ui.LibraryRow
import app.unchuko.ui.LocalBottomInset
import app.unchuko.ui.LocalSnackbar

/** Figma "05 Library". */
@Composable
fun LibraryScreen(
    vm: LibraryViewModel,
    onPlay: (itemId: Long, audioOnly: Boolean) -> Unit,
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbar = LocalSnackbar.current
    var menuFor by remember { mutableStateOf<LibraryItem?>(null) }
    var confirmDelete by remember { mutableStateOf<LibraryItem?>(null) }

    LaunchedEffect(vm) { vm.messages.collect { snackbar.showSnackbar(it) } }

    val viewModes by vm.viewModes.collectAsStateWithLifecycle()
    val mode = viewModes?.forSegment(state.segment)
    val grid = rememberLazyGridState()
    val list = rememberLazyListState()
    // The grid and the list keep their own states; when the shown one changes (toggle or segment), the new one
    // starts at the old one's first item, so the collapsing title stays in step with what's on screen.
    val shown = remember { ShownMode() }
    if (mode != null && shown.mode != mode) {
        shown.mode?.let { old -> carryScrollPosition(stateFor(old, grid, list), stateFor(mode, grid, list)) }
        shown.mode = mode
    }
    val onLongPress: (LibraryItem) -> Unit = { menuFor = it }

    CollapsingLargeTitleScaffold(
        title = "Library",
        scrollState = stateFor(mode ?: LibraryViewMode.Grid, grid, list),
        trailing = {
            when (mode) {
                LibraryViewMode.Grid ->
                    CircleIconButton(UIcons.ListView, contentDescription = "Show as list", onClick = vm::toggleViewMode)
                LibraryViewMode.List ->
                    CircleIconButton(UIcons.Grid, contentDescription = "Show as grid", onClick = vm::toggleViewMode)
                null -> Unit // not read yet: nothing to toggle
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
        val bottom = LocalBottomInset.current + 20.dp
        when (mode) {
            LibraryViewMode.Grid -> BoxWithConstraints(Modifier.fillMaxSize()) {
                val gap = 14.dp
                val cell = (maxWidth - 32.dp - gap) / 2
                LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    state = grid,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = bottom),
                    horizontalArrangement = Arrangement.spacedBy(gap),
                    verticalArrangement = Arrangement.spacedBy(gap),
                ) {
                    item(span = { GridItemSpan(maxLineSpan) }, key = HEADER_KEY) { LibraryHeader(state, vm) }
                    gridItems(state.items, key = { it.id }) { item ->
                        LibraryCard(
                            item = item,
                            width = cell,
                            onClick = { onPlay(item.id, false) },
                            onLongClick = { onLongPress(item) },
                            selectionMode = false,
                            selected = false,
                        )
                    }
                }
            }
            LibraryViewMode.List -> LazyColumn(
                state = list,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 8.dp, bottom = bottom),
            ) {
                item(key = HEADER_KEY) {
                    // Same width as in the grid (so the same height), and the grid's 14dp gap with the rows' 8dp.
                    LibraryHeader(state, vm, Modifier.padding(start = 16.dp, end = 16.dp, bottom = 6.dp))
                }
                items(state.items, key = { it.id }) { item ->
                    LibraryRow(
                        item = item,
                        onClick = { onPlay(item.id, false) },
                        onLongClick = { onLongPress(item) },
                        selectionMode = false,
                        selected = false,
                    )
                }
            }
            null -> Unit // the setting loads in a moment; no default-layout flash
        }
    }

    menuFor?.let { item ->
        LibraryItemMenu(
            item = item,
            onDismiss = { menuFor = null },
            onPlay = { onPlay(item.id, false) },
            onPlayAudio = { onPlay(item.id, true) },
            onHide = { vm.hide(item) },
            onDelete = { confirmDelete = item },
            onShare = { shareFile(context, item) },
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

/** The grid/list mode the screen last showed (plain holder: read and written only during composition). */
private class ShownMode(var mode: LibraryViewMode? = null)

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
        ImportBanner()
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
