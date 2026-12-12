package app.unchuko.downloads

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import app.unchuko.design.Radius
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.unchuko.data.settings.SettingsStore
import app.unchuko.design.UIcons
import app.unchuko.design.UnchukoTheme
import app.unchuko.design.components.CollapsingLargeTitleScaffold
import app.unchuko.design.components.ItemState
import app.unchuko.design.components.UChip
import app.unchuko.design.components.UChipKind
import app.unchuko.design.components.UDownloadItem
import app.unchuko.design.components.USeparator
import app.unchuko.design.components.glass
import app.unchuko.design.motion.UMotion
import app.unchuko.design.motion.containerEnter
import app.unchuko.design.motion.containerExit
import app.unchuko.design.motion.listItemMotion
import app.unchuko.design.motion.orSnap
import app.unchuko.download.DownloadQueue
import app.unchuko.download.ErrorCopy
import app.unchuko.engine.UpdateOutcome
import app.unchuko.engine.YtDlpUpdater
import app.unchuko.library.selection.LibrarySelectionTopBar
import app.unchuko.library.selection.SelectionAction
import app.unchuko.library.selection.SelectionBackHandler
import app.unchuko.player.HIDDEN_TITLE
import app.unchuko.ui.containHorizontalScroll
import app.unchuko.ui.LocalBottomInset
import app.unchuko.ui.LocalSnackbar

/** Production [DownloadActions]: the queue, the yt-dlp updater and download settings. */
class QueueDownloadActions(
    private val queue: DownloadQueue,
    private val updater: YtDlpUpdater,
    private val settings: SettingsStore,
) : DownloadActions {
    override suspend fun pause(id: Long) = queue.pause(id)
    override suspend fun resume(id: Long) = queue.resume(id)
    override suspend fun retry(id: Long) = queue.retry(id)
    override suspend fun cancel(id: Long) = queue.cancel(id)
    override suspend fun pauseAll() = queue.pauseAll()
    override suspend fun resumeAll() = queue.resumeAll()
    override suspend fun updateEngine(): UpdateOutcome = updater.updateIfNewer()
    override suspend fun setWifiOnly(on: Boolean) = settings.updateDownloads { it.copy(wifiOnly = on) }
    override suspend fun setWhileCharging(on: Boolean) = settings.updateDownloads { it.copy(whileChargingOnly = on) }
}

/** Figma "04 Downloads". Long-press a row to select rows; the selection bars then replace the header actions. */
@Composable
fun DownloadsScreen(
    vm: DownloadsViewModel,
    onOpenLogin: (siteKey: String, taskId: Long) -> Unit,
    onPlay: (itemId: Long) -> Unit,
    /** False once another tab is settled on: ends a selection. */
    isCurrentTab: Boolean = true,
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val snackbar = LocalSnackbar.current
    val density = LocalDensity.current
    // Not delegated: this screen never reads the set itself, so toggling one row recomposes only that row.
    val selected = vm.selected.collectAsStateWithLifecycle()
    val isSelected: (Long) -> Boolean = remember(selected) { { id -> id in selected.value } }
    val selectionMode by vm.selectionMode.collectAsStateWithLifecycle()
    var actionBarHeight by remember { mutableStateOf(0.dp) }

    LaunchedEffect(vm) {
        vm.refreshStorage()
        vm.events.collect { e ->
            when (e) {
                is DownloadsEvent.OpenLogin -> onOpenLogin(e.siteKey, e.taskId)
                is DownloadsEvent.OpenPlayer -> onPlay(e.itemId)
                is DownloadsEvent.Message -> snackbar.showSnackbar(e.text)
            }
        }
    }
    LaunchedEffect(isCurrentTab) { if (!isCurrentTab) vm.clearSelection() }
    SelectionBackHandler(enabled = selectionMode && isCurrentTab, onBack = vm::clearSelection)

    val reduced = UnchukoTheme.reducedMotion
    // The list's end padding follows the action bar in and out instead of jumping.
    val actionBarSpace by animateDpAsState(
        if (selectionMode) actionBarHeight else 0.dp,
        UMotion.standardTween<Dp>(UMotion.MediumMillis).orSnap(reduced),
        label = "actionBarSpace",
    )
    val list = rememberLazyListState()
    Box(Modifier.fillMaxSize()) {
        CollapsingLargeTitleScaffold(
            title = "Downloads",
            scrollState = list,
            // The selection top bar covers the header's bar: TalkBack must not reach the title underneath too.
            topBarCovered = selectionMode,
            pinned = {
                Row(
                    modifier = Modifier.containHorizontalScroll().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    UChip("Wi-Fi only", selected = state.wifiOnly, onClick = vm::toggleWifiOnly, kind = UChipKind.Toggle)
                    UChip("While charging", selected = state.whileCharging, onClick = vm::toggleWhileCharging, kind = UChipKind.Toggle)
                    // One toggle; same text-only chip, so the pinned row keeps its height.
                    val allPaused = state.bulkAction == BulkAction.ResumeAll
                    UChip(
                        if (allPaused) "Resume all" else "Pause all",
                        selected = false,
                        onClick = vm::toggleAll,
                        kind = UChipKind.Action,
                        stateDescription = bulkActionStateDescription(state.bulkAction),
                    )
                }
            },
        ) {
            // Lazy: only the visible rows compose, and each progress tick redraws only the rows that changed.
            val sections = listOf(
                DownloadSection("progress", "IN PROGRESS · ${state.inProgress.size}", state.inProgress),
                DownloadSection("attention", "NEEDS ATTENTION", state.attention),
                DownloadSection("completed", "COMPLETED", state.completed),
            ).filter { it.rows.isNotEmpty() }
            // The 20 dp the old spacedBy column put before its bottom spacer (none when the list is empty).
            val bottomGap = if (sections.isNotEmpty() || state.storage != null) SECTION_GAP else 0.dp
            LazyColumn(
                state = list,
                modifier = Modifier.fillMaxSize().testTag(DOWNLOADS_LIST_TAG),
                contentPadding = PaddingValues(
                    start = 16.dp, end = 16.dp, top = 8.dp, bottom = bottomGap + LocalBottomInset.current + actionBarSpace,
                ),
            ) {
                // Only task rows have keys. Headers and storage keep index keys, so at the top a section that appears
                // above (e.g. a new download) shows at the top as before, instead of the list keeping the old first
                // item in place and scrolling the new one out of view.
                sections.forEachIndexed { s, section ->
                    item(contentType = "header") {
                        // The 20 dp between blocks the old spacedBy column put there.
                        SectionLabel(section.label, Modifier.padding(top = if (s > 0) SECTION_GAP else 0.dp))
                    }
                    itemsIndexed(
                        section.rows,
                        key = { _, row -> row.id },
                        contentType = { _, row -> row.state },
                    ) { i, row ->
                        DownloadGroupRow(
                            row, first = i == 0, last = i == section.rows.lastIndex, selectionMode, isSelected, vm,
                            listItemMotion(reduced),
                        )
                    }
                }
                state.storage?.let { stats ->
                    item(contentType = "storage") {
                        StorageOverview(stats, Modifier.padding(top = if (sections.isNotEmpty()) SECTION_GAP else 0.dp))
                    }
                }
            }
        }
        DownloadSelectionBars(
            vm = vm,
            selectionMode = selectionMode,
            onActionBarHeight = { actionBarHeight = with(density) { it.toDp() } },
        )
    }

    val detailsId by vm.detailsId.collectAsStateWithLifecycle()
    // Looked up in the live list: once retried the row leaves "Needs attention" and the sheet closes.
    detailsId?.let { id -> state.attention.firstOrNull { it.id == id } }?.let { row ->
        FailureDetailsSheet(
            row,
            onRetry = { vm.retryFromDetails(row.id) },
            onRemove = { vm.removeFromDetails(row.id) },
            onClose = vm::closeDetails,
        )
    }
}

const val DOWNLOADS_LIST_TAG = "downloads-list"
const val DOWNLOADS_SELECTION_ACTION_BAR_TAG = "downloads_selection_action_bar"
private val SECTION_GAP = 20.dp

/**
 * Test hook: called each time a row ("row 3") or the selection bars ("bars") compose, to check that toggling one
 * row recomposes only that row and that progress ticks don't recompose the bars. Null (only the read) outside tests.
 */
internal val LocalDownloadsComposed = staticCompositionLocalOf<((String) -> Unit)?> { null }

private data class DownloadSection(val key: String, val label: String, val rows: List<DownloadRow>)

/** A section's label, as [UGroup] draws it above its card. */
@Composable
private fun SectionLabel(label: String, modifier: Modifier = Modifier) {
    Text(
        text = label,
        style = UnchukoTheme.type.footnote,
        color = UnchukoTheme.colors.label2,
        modifier = modifier.padding(start = 16.dp, bottom = 7.dp),
    )
}

/**
 * One row of a section card, as its own lazy item: the card's rounded corners go on the first and last rows,
 * with a separator above every row but the first (the same look as [UGroup] with [USeparator]s).
 *
 * Long-press selects the row; while selecting, a tap toggles it. Otherwise a failed row's tap is its fix (or its
 * details), a finished row's tap plays it, and a running row's body has no tap (only its own button pauses).
 * While selecting the long press is off, so TalkBack offers the row one action: Select/Deselect.
 * The row reads only its own `id in selected` (a derived state), so toggling another row doesn't recompose it.
 */
@Composable
private fun DownloadGroupRow(
    row: DownloadRow,
    first: Boolean,
    last: Boolean,
    selectionMode: Boolean,
    isSelected: (Long) -> Boolean,
    vm: DownloadsViewModel,
    modifier: Modifier = Modifier,
) {
    val selected by remember(row.id, isSelected) { derivedStateOf { isSelected(row.id) } }
    LocalDownloadsComposed.current?.let { probe -> SideEffect { probe("row ${row.id}") } }
    val top = if (first) Radius.md else 0.dp
    val bottom = if (last) Radius.md else 0.dp
    val playable = row.state == ItemState.Done && row.libraryItemId != null
    val toggle = { vm.toggleSelection(row.id) }
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom))
            .background(UnchukoTheme.colors.surface),
    ) {
        if (!first) USeparator()
        UDownloadItem(
            title = row.title,
            status = row.status,
            state = row.state,
            progress = row.progress,
            thumbnail = row.thumbnail,
            retryable = ErrorCopy.canRetry(row.errorKind),
            onAction = { vm.onRowAction(row) },
            onClick = when {
                selectionMode -> toggle
                row.state == ItemState.Failed || playable -> { { vm.onRowAction(row) } }
                else -> null
            },
            onLongClick = if (selectionMode) null else { { vm.startSelection(row.id) } },
            onClickLabel = if (playable) "Play" else null,
            onLongClickLabel = "Select",
            selectionMode = selectionMode,
            selected = selected,
        )
    }
}

/**
 * The selection's top bar (Cancel, "3 selected", Select all) over the header and its action bar above the tab
 * bar, plus their confirmations. Reads the selection summary itself, so progress ticks (which don't change it)
 * and the list never recompose the bars, and toggling a row recomposes only the bars and that row.
 */
@Composable
private fun BoxScope.DownloadSelectionBars(
    vm: DownloadsViewModel,
    selectionMode: Boolean,
    onActionBarHeight: (Int) -> Unit,
) {
    val summary by vm.selectionSummary.collectAsStateWithLifecycle()
    val busy by vm.selectionBusy.collectAsStateWithLifecycle()
    LocalDownloadsComposed.current?.let { probe -> SideEffect { probe("bars") } }
    var dialog by remember { mutableStateOf<SelectionDialog?>(null) }
    // A selection that ended while a confirmation was up (pruned away) must not bring it back next time.
    LaunchedEffect(selectionMode) { if (!selectionMode) dialog = null }
    // While the bars animate out the selection is already empty: keep showing what they last showed.
    val memory = remember { SummaryMemory() }
    summary?.let { memory.last = it }
    val shown = memory.last
    val reduced = UnchukoTheme.reducedMotion

    // The bars stay on screen while they animate out; by then the selection has ended, so taps do nothing.
    fun whileSelecting(action: () -> Unit): () -> Unit = { if (vm.selectionMode.value) action() }
    // The dialog keeps the selection as it opened: confirming acts on what it said, not on what changed since.
    fun confirm(bulk: (DownloadSelectionSnapshot) -> SelectionDialog) {
        val snapshot = vm.snapshotSelection() ?: return
        // One row: the same dialog the row's own remove always showed (its title, its choices).
        dialog = snapshot.rows.singleOrNull()?.let { SelectionDialog.Single(snapshot) } ?: bulk(snapshot)
    }

    AnimatedVisibility(
        visible = selectionMode,
        enter = containerEnter(expandFrom = Alignment.Top, reduced = reduced),
        exit = containerExit(shrinkTowards = Alignment.Top, reduced = reduced),
        modifier = Modifier.align(Alignment.TopCenter).windowInsetsPadding(WindowInsets.statusBars),
    ) {
        LibrarySelectionTopBar(
            count = shown?.count ?: 0,
            allSelected = shown?.allSelected ?: false,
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
        DownloadsSelectionActionBar(
            actions = shown?.actions.orEmpty(),
            enabled = !busy,
            onAction = { action ->
                if (vm.selectionMode.value) when (action) {
                    DownloadSelectionAction.CancelDownload -> confirm(SelectionDialog::BulkCancel)
                    DownloadSelectionAction.RemoveFromList, DownloadSelectionAction.DeleteFiles ->
                        confirm(SelectionDialog::BulkRemove)
                    DownloadSelectionAction.Retry -> vm.retrySelection()
                    DownloadSelectionAction.Details -> vm.showSelectionDetails()
                }
            },
            modifier = Modifier.onSizeChanged { onActionBarHeight(it.height) },
        )
    }

    when (val d = dialog) {
        null -> Unit
        is SelectionDialog.Single -> RemoveConfirmDialog(
            row = d.snapshot.rows.single(),
            onCancel = { dialog = null },
            onRemoveFromList = {
                dialog = null
                if (d.snapshot.rows.single().isActive) vm.cancel(d.snapshot) else vm.remove(d.snapshot, deleteFiles = false)
            },
            onDeleteFileToo = {
                dialog = null
                vm.remove(d.snapshot, deleteFiles = true)
            },
        )
        is SelectionDialog.BulkRemove -> BulkRemoveConfirmDialog(
            summary = d.snapshot.summary,
            onCancel = { dialog = null },
            onRemoveFromList = {
                dialog = null
                vm.remove(d.snapshot, deleteFiles = false)
            },
            onDeleteFilesToo = {
                dialog = null
                vm.remove(d.snapshot, deleteFiles = true)
            },
        )
        is SelectionDialog.BulkCancel -> BulkCancelConfirmDialog(
            count = d.snapshot.summary.active,
            onCancel = { dialog = null },
            onConfirm = {
                dialog = null
                vm.cancel(d.snapshot)
            },
        )
    }
}

private class SummaryMemory {
    var last: DownloadSelectionSummary? = null
}

/** An open confirmation, holding the selection as it was when it opened. */
private sealed interface SelectionDialog {
    val snapshot: DownloadSelectionSnapshot

    data class Single(override val snapshot: DownloadSelectionSnapshot) : SelectionDialog
    data class BulkRemove(override val snapshot: DownloadSelectionSnapshot) : SelectionDialog
    data class BulkCancel(override val snapshot: DownloadSelectionSnapshot) : SelectionDialog
}

/** The selection's bottom bar: the actions that apply to what's selected, same glass as the Library's. */
@Composable
private fun DownloadsSelectionActionBar(
    actions: List<DownloadSelectionAction>,
    enabled: Boolean,
    onAction: (DownloadSelectionAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = UnchukoTheme.colors
    Row(
        modifier
            .fillMaxWidth()
            .glass(color = colors.glass, alpha = 0.82f, hairlineTop = true)
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .testTag(DOWNLOADS_SELECTION_ACTION_BAR_TAG),
        horizontalArrangement = Arrangement.SpaceEvenly,
    ) {
        for (action in actions) {
            val (icon, label, tint) = when (action) {
                DownloadSelectionAction.CancelDownload -> Triple(UIcons.CloseCircle, "Cancel download", colors.danger)
                DownloadSelectionAction.RemoveFromList -> Triple(UIcons.Close, "Remove from list", colors.accent)
                DownloadSelectionAction.DeleteFiles -> Triple(UIcons.Trash, "Delete files", colors.danger)
                DownloadSelectionAction.Retry -> Triple(UIcons.Retry, "Retry", colors.accent)
                DownloadSelectionAction.Details -> Triple(UIcons.Info, "Details", colors.accent)
            }
            SelectionAction(icon, label, tint, enabled) { onAction(action) }
        }
    }
}

/**
 * Remove N downloads: "Remove 4 downloads?", what else happens ("2 in progress will be cancelled. 3 files stay in
 * Library."), then Remove from list, Delete files too (only with files) and Cancel. Counts only: never a title.
 */
@Composable
private fun BulkRemoveConfirmDialog(
    summary: DownloadSelectionSummary,
    onCancel: () -> Unit,
    onRemoveFromList: () -> Unit,
    onDeleteFilesToo: () -> Unit,
) {
    val colors = UnchukoTheme.colors
    val body = bulkRemoveBody(summary.active, summary.files)
    AlertDialog(
        onDismissRequest = onCancel,
        containerColor = colors.surface,
        title = { Text(bulkRemoveTitle(summary.count), style = UnchukoTheme.type.headline, color = colors.label) },
        text = body?.let { { Text(it, style = UnchukoTheme.type.subhead, color = colors.label2) } },
        confirmButton = {
            Column {
                TextButton(onClick = onRemoveFromList) {
                    Text("Remove from list", style = UnchukoTheme.type.body, color = colors.accent)
                }
                if (summary.files > 0) {
                    TextButton(onClick = onDeleteFilesToo) {
                        Text("Delete files too", style = UnchukoTheme.type.headline, color = colors.danger)
                    }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onCancel) {
                Text("Cancel", style = UnchukoTheme.type.body, color = colors.accent)
            }
        },
    )
}

/** Cancel N downloads in progress (finished files are untouched). */
@Composable
private fun BulkCancelConfirmDialog(count: Int, onCancel: () -> Unit, onConfirm: () -> Unit) {
    val colors = UnchukoTheme.colors
    AlertDialog(
        onDismissRequest = onCancel,
        containerColor = colors.surface,
        title = { Text(bulkCancelTitle(count), style = UnchukoTheme.type.headline, color = colors.label) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text("Cancel downloads", style = UnchukoTheme.type.headline, color = colors.danger)
            }
        },
        dismissButton = {
            TextButton(onClick = onCancel) {
                Text("Keep", style = UnchukoTheme.type.body, color = colors.accent)
            }
        },
    )
}

/** Confirm removal: for active downloads, shows "Cancel"; for completed with library item, shows two options. */
@Composable
private fun RemoveConfirmDialog(
    row: DownloadRow,
    onCancel: () -> Unit,
    onRemoveFromList: () -> Unit,
    onDeleteFileToo: () -> Unit,
) {
    val colors = UnchukoTheme.colors
    val options = removeOptions(row.state, row.libraryItemId != null)
    val displayTitle = if (row.isHidden) HIDDEN_TITLE else row.title

    AlertDialog(
        onDismissRequest = onCancel,
        containerColor = colors.surface,
        title = {
            val titleText = when {
                RemoveOption.Cancel in options -> "Cancel \"$displayTitle\"?"
                else -> "Remove \"$displayTitle\"?"
            }
            Text(titleText, style = UnchukoTheme.type.headline, color = colors.label)
        },
        text = when {
            RemoveOption.Cancel in options -> null
            RemoveOption.DeleteFileToo in options -> {
                { Text("Choose an action:", style = UnchukoTheme.type.subhead, color = colors.label2) }
            }
            else -> {
                { Text("This removes the entry from Downloads.", style = UnchukoTheme.type.subhead, color = colors.label2) }
            }
        },
        confirmButton = {
            Column {
                when {
                    RemoveOption.Cancel in options -> {
                        TextButton(onClick = onRemoveFromList) {
                            Text("Cancel download", style = UnchukoTheme.type.headline, color = colors.danger)
                        }
                    }
                    RemoveOption.DeleteFileToo in options -> {
                        TextButton(onClick = onRemoveFromList) {
                            Text("Remove from list", style = UnchukoTheme.type.body, color = colors.accent)
                        }
                        TextButton(onClick = onDeleteFileToo) {
                            Text("Delete file too", style = UnchukoTheme.type.headline, color = colors.danger)
                        }
                    }
                    else -> {
                        TextButton(onClick = onRemoveFromList) {
                            Text("Remove", style = UnchukoTheme.type.headline, color = colors.danger)
                        }
                    }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onCancel) {
                Text("Cancel", style = UnchukoTheme.type.body, color = colors.accent)
            }
        },
    )
}
