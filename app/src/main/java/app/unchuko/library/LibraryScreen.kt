package app.unchuko.library

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.unchuko.data.entities.LibraryItem
import app.unchuko.design.UIcons
import app.unchuko.design.UnchukoTheme
import app.unchuko.design.components.CollapsingLargeTitleScaffold
import app.unchuko.design.components.UChip
import app.unchuko.design.components.USearchField
import app.unchuko.design.components.USegmented
import app.unchuko.ui.containHorizontalScroll
import app.unchuko.ui.LibraryCard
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
    var searching by rememberSaveable { mutableStateOf(state.query.isNotEmpty()) }
    var menuFor by remember { mutableStateOf<LibraryItem?>(null) }
    var confirmDelete by remember { mutableStateOf<LibraryItem?>(null) }

    LaunchedEffect(vm) { vm.messages.collect { snackbar.showSnackbar(it) } }

    val grid = rememberLazyGridState()
    CollapsingLargeTitleScaffold(
        title = "Library",
        scrollState = grid,
        trailing = {
            Icon(
                UIcons.Search,
                contentDescription = "Search",
                tint = UnchukoTheme.colors.accent,
                modifier = Modifier.size(24.dp).clickable {
                    searching = !searching
                    if (!searching) vm.setQuery("")
                },
            )
        },
        pinned = {
            if (searching) {
                USearchField(
                    value = state.query,
                    onValueChange = vm::setQuery,
                    placeholder = "Search",
                    onPasteClick = {},
                )
            }
            USegmented(
                options = listOf("Videos", "Music"),
                selectedIndex = state.segment,
                onSelect = vm::selectSegment,
            )
        },
    ) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val gap = 14.dp
            val cell = (maxWidth - 32.dp - gap) / 2
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                state = grid,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 16.dp, end = 16.dp, top = 8.dp, bottom = LocalBottomInset.current + 20.dp,
                ),
                horizontalArrangement = Arrangement.spacedBy(gap),
                verticalArrangement = Arrangement.spacedBy(gap),
            ) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "header") {
                    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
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
                items(state.items, key = { it.id }) { item ->
                    LibraryCard(
                        item = item,
                        width = cell,
                        onClick = { onPlay(item.id, false) },
                        onLongClick = { menuFor = item },
                    )
                }
            }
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
