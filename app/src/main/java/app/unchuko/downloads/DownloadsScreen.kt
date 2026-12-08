package app.unchuko.downloads

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import app.unchuko.design.components.UGroup
import app.unchuko.design.components.USeparator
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
    onOpenLogin: (siteKey: String) -> Unit,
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
                is DownloadsEvent.OpenLogin -> onOpenLogin(e.siteKey)
                is DownloadsEvent.OpenPlayer -> onPlay(e.itemId)
                is DownloadsEvent.Message -> snackbar.showSnackbar(e.text)
            }
        }
    }

    val scroll = rememberScrollState()
    CollapsingLargeTitleScaffold(
        title = "Downloads",
        scrollState = scroll,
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
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scroll)
                .padding(start = 16.dp, end = 16.dp, top = 8.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Section("IN PROGRESS · ${state.inProgress.size}", state.inProgress, state.editing, vm, onRemove = { confirmRemove = it })
            Section("NEEDS ATTENTION", state.attention, state.editing, vm, onRemove = { confirmRemove = it })
            Section("COMPLETED", state.completed, state.editing, vm, onRemove = { confirmRemove = it })

            state.storage?.let { StorageOverview(it) }

            Spacer(Modifier.height(LocalBottomInset.current))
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

@Composable
private fun Section(
    label: String,
    rows: List<DownloadRow>,
    editing: Boolean,
    vm: DownloadsViewModel,
    onRemove: (DownloadRow) -> Unit,
) {
    if (rows.isEmpty()) return
    UGroup(label = label) {
        rows.forEachIndexed { i, row ->
            if (i > 0) USeparator()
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
                    modifier = Modifier.weight(1f).then(
                        if (row.state == ItemState.Failed && !editing) {
                            Modifier.combinedClickable(onClick = { vm.onRowAction(row) }, onLongClick = { vm.showDetails(row.id) })
                        } else Modifier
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
