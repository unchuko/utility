package app.unchuko.downloads

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.unchuko.data.settings.SettingsStore
import app.unchuko.design.UIcons
import app.unchuko.design.UnchukoTheme
import app.unchuko.design.components.CollapsingLargeTitleScaffold
import app.unchuko.design.components.ItemState
import app.unchuko.design.components.UChip
import app.unchuko.design.components.UChipKind
import app.unchuko.design.components.minimumTouchTarget
import app.unchuko.design.components.UDownloadItem
import app.unchuko.design.components.USeparator
import app.unchuko.design.motion.listItemMotion
import app.unchuko.download.DownloadQueue
import app.unchuko.engine.UpdateOutcome
import app.unchuko.engine.YtDlpUpdater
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

/** Figma "04 Downloads". */
@Composable
fun DownloadsScreen(
    vm: DownloadsViewModel,
    onOpenLogin: (siteKey: String, taskId: Long) -> Unit,
    onPlay: (itemId: Long) -> Unit,
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val snackbar = LocalSnackbar.current
    val colors = UnchukoTheme.colors
    var confirmRemove by remember { mutableStateOf<DownloadRow?>(null) }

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

    val list = rememberLazyListState()
    CollapsingLargeTitleScaffold(
        title = "Downloads",
        scrollState = list,
        trailing = {
            Box(
                Modifier.minimumTouchTarget().clickable(role = Role.Button, onClick = vm::toggleEditing),
                contentAlignment = Alignment.Center,
            ) {
                Text(if (state.editing) "Done" else "Edit", style = UnchukoTheme.type.body, color = colors.accent)
            }
        },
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
        val onRemove: (DownloadRow) -> Unit = { confirmRemove = it }
        // The 20 dp the old spacedBy column put before its bottom spacer (none when the list is empty).
        val bottomGap = if (sections.isNotEmpty() || state.storage != null) SECTION_GAP else 0.dp
        val reduced = UnchukoTheme.reducedMotion
        LazyColumn(
            state = list,
            modifier = Modifier.fillMaxSize().testTag(DOWNLOADS_LIST_TAG),
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp, top = 8.dp, bottom = bottomGap + LocalBottomInset.current,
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
                        row, first = i == 0, last = i == section.rows.lastIndex, state.editing, vm, onRemove,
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

    confirmRemove?.let { row ->
        RemoveConfirmDialog(
            row = row,
            onCancel = { confirmRemove = null },
            onRemoveFromList = {
                confirmRemove = null
                vm.remove(row.id)
            },
            onDeleteFileToo = {
                confirmRemove = null
                row.libraryItemId?.let { vm.removeWithDelete(row.id, it) }
            },
        )
    }
}

const val DOWNLOADS_LIST_TAG = "downloads-list"
private val SECTION_GAP = 20.dp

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
 */
@Composable
private fun DownloadGroupRow(
    row: DownloadRow,
    first: Boolean,
    last: Boolean,
    editing: Boolean,
    vm: DownloadsViewModel,
    onRemove: (DownloadRow) -> Unit,
    modifier: Modifier = Modifier,
) {
    val top = if (first) Radius.md else 0.dp
    val bottom = if (last) Radius.md else 0.dp
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom))
            .background(UnchukoTheme.colors.surface),
    ) {
        if (!first) USeparator()
        Row(verticalAlignment = Alignment.CenterVertically) {
            UDownloadItem(
                title = row.title,
                status = row.status,
                state = row.state,
                progress = row.progress,
                thumbnail = row.thumbnail,
                retryable = app.unchuko.download.ErrorCopy.canRetry(row.errorKind),
                onAction = { vm.onRowAction(row) },
                // Failed rows: tap = the row action; long-press = details (also for sign-in / update fixes).
                // Done rows: tap anywhere plays it, like the ✓. Running rows keep the button only (no stray pause).
                modifier = Modifier.weight(1f).then(
                    when {
                        editing -> Modifier
                        row.state == ItemState.Failed ->
                            Modifier.combinedClickable(onClick = { vm.onRowAction(row) }, onLongClick = { vm.showDetails(row.id) })
                        row.state == ItemState.Done && row.libraryItemId != null ->
                            Modifier.clickable(onClickLabel = "Play", role = Role.Button) { vm.onRowAction(row) }
                        else -> Modifier
                    }
                ),
            )
            if (editing) {
                Box(
                    Modifier
                        .background(UnchukoTheme.colors.surface)
                        .clickable { onRemove(row) }
                        .padding(end = 16.dp, start = 4.dp, top = 12.dp, bottom = 12.dp),
                ) {
                    Icon(
                        UIcons.Trash,
                        contentDescription = "Remove",
                        tint = UnchukoTheme.colors.danger,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
        }
    }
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
