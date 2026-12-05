package app.unchuko.sheet

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.unchuko.design.Spacing
import app.unchuko.design.UnchukoTheme
import app.unchuko.design.components.UChip
import app.unchuko.engine.model.MediaInfo
import coil3.compose.AsyncImage
import kotlinx.coroutines.launch

/**
 * Playlist / channel links: pick entries, then "Download N videos". Nothing is queued before that tap.
 * Empty listings (e.g. YouTube Music artist pages) never get here: the sheet shows an error instead.
 */
@Composable
fun ColumnScope.PlaylistPicker(vm: FormatSheetViewModel, state: SheetState, info: MediaInfo, actions: SheetActions) {
    val colors = UnchukoTheme.colors
    val scope = rememberCoroutineScope()
    val playlist = state.playlist ?: return
    val visible = vm.visibleEntries()
    val count = visible.count { it.index in playlist.selected }
    val showThumbs = remember(info.entries) { info.entries.any { it.thumbnailUrl != null } }

    LazyColumn(Modifier.weight(1f, fill = false)) {
        item { SheetHeader(info, state.siteName, actions.onClose) }
        item {
            PresetChips(state, vm::applyPreset)
            Spacer(Modifier.height(Spacing.md))
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = Spacing.lg),
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                PlaylistFilter.entries.forEach { f ->
                    UChip(label = f.label, selected = f == playlist.filter, onClick = { vm.setPlaylistFilter(f) })
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = Spacing.lg, vertical = Spacing.md),
                horizontalArrangement = Arrangement.End,
            ) {
                Text(
                    "Select all",
                    style = UnchukoTheme.type.subheadEmphasized,
                    color = colors.accent,
                    modifier = Modifier.clickable(onClick = vm::selectAllVisible),
                )
            }
        }
        items(visible, key = { it.index }) { (index, entry) ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { vm.togglePlaylistEntry(index) }
                    .padding(horizontal = Spacing.sm, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(
                    checked = index in playlist.selected,
                    onCheckedChange = { vm.togglePlaylistEntry(index) },
                    colors = CheckboxDefaults.colors(checkedColor = colors.accent, uncheckedColor = colors.label3),
                )
                if (showThumbs) {
                    // Same slot on every row (a plain box when this entry has no art) so titles line up.
                    AsyncImage(
                        model = entry.thumbnailUrl,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .padding(end = Spacing.md)
                            .size(width = 64.dp, height = 36.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(colors.fill),
                    )
                }
                Column(Modifier.weight(1f).padding(end = Spacing.lg)) {
                    Text(entry.title, style = UnchukoTheme.type.body, color = colors.label, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    entry.durationSec?.let {
                        Text(FormatSheetViewModel.mss(it), style = UnchukoTheme.type.footnote, color = colors.label2)
                    }
                }
            }
        }
        item { Spacer(Modifier.height(Spacing.lg)) }
    }
    ActionBar(
        title = if (count == 1) "1 item selected" else "$count items selected",
        detail = null,
        detailIsWarning = false,
        button = if (count == 1) "Download 1 video" else "Download $count videos",
        enabled = count > 0 && !state.submitting,
        onClick = { scope.launch { if (vm.confirmPlaylist().isNotEmpty()) actions.onQueued() } },
    )
}
