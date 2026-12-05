package app.unchuko.downloads

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.unchuko.data.settings.SettingsStore
import app.unchuko.design.UIcons
import app.unchuko.design.UnchukoTheme
import app.unchuko.design.components.UChip
import app.unchuko.design.components.UDownloadItem
import app.unchuko.design.components.UGroup
import app.unchuko.design.components.USeparator
import app.unchuko.download.DownloadQueue
import app.unchuko.engine.UpdateOutcome
import app.unchuko.engine.YtDlpUpdater
import app.unchuko.ui.LargeTitleHeader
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

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .windowInsetsPadding(WindowInsets.statusBars)
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        LargeTitleHeader("Downloads") {
            Text(
                if (state.editing) "Done" else "Edit",
                style = UnchukoTheme.type.body,
                color = colors.accent,
                modifier = Modifier.clickable(onClick = vm::toggleEditing),
            )
        }

        Row(
            modifier = Modifier.containHorizontalScroll().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            UChip("Wi-Fi only", selected = state.wifiOnly, onClick = vm::toggleWifiOnly)
            UChip("While charging", selected = state.whileCharging, onClick = vm::toggleWhileCharging)
            UChip("Pause all", selected = false, onClick = vm::pauseAll)
        }

        Section("IN PROGRESS · ${state.inProgress.size}", state.inProgress, state.editing, vm)
        Section("NEEDS ATTENTION", state.attention, state.editing, vm)
        Section("COMPLETED", state.completed, state.editing, vm)

        state.storage?.let { StorageOverview(it) }

        Spacer(Modifier.height(LocalBottomInset.current))
    }
}

@Composable
private fun Section(label: String, rows: List<DownloadRow>, editing: Boolean, vm: DownloadsViewModel) {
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
                    onAction = { vm.onRowAction(row) },
                    modifier = Modifier.weight(1f),
                )
                if (editing) {
                    Box(
                        Modifier
                            .background(UnchukoTheme.colors.surface)
                            .clickable { vm.remove(row.id) }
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
