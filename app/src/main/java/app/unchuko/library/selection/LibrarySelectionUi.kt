package app.unchuko.library.selection

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.unchuko.data.entities.MediaKind
import app.unchuko.design.UIcons
import app.unchuko.design.UnchukoTheme
import app.unchuko.design.components.glass

/** Test tags for the selection UI. */
object LibrarySelectionTags {
    const val TopBar = "library_selection_top_bar"
    const val ActionBar = "library_selection_action_bar"
}

/**
 * Selection-mode replacement for the Library header's top bar: Cancel, "3 selected", Select all / Deselect all.
 * Opaque ([UnchukoTheme] bg) and at least as tall as the header's bar (44dp), so it can be laid over it.
 * Deselect all empties the selection, which ends selection mode, so it calls [onClear] like Cancel.
 */
@Composable
fun LibrarySelectionTopBar(
    count: Int,
    allSelected: Boolean,
    onSelectAll: () -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = UnchukoTheme.colors
    Row(
        modifier
            .fillMaxWidth()
            .background(colors.bg)
            .heightIn(min = 44.dp)
            .padding(horizontal = 4.dp)
            .testTag(LibrarySelectionTags.TopBar),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextButton(onClick = onClear) {
            Text("Cancel", style = UnchukoTheme.type.body, color = colors.accent)
        }
        Text(
            "$count selected",
            style = UnchukoTheme.type.headline,
            color = colors.label,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .semantics {
                    heading()
                    liveRegion = LiveRegionMode.Polite
                },
        )
        TextButton(onClick = if (allSelected) onClear else onSelectAll) {
            Text(if (allSelected) "Deselect all" else "Select all", style = UnchukoTheme.type.body, color = colors.accent)
        }
    }
}

/**
 * Bottom action bar for the selection: Play, Add to queue, Hide, Delete. Same glass as the tab bar; it has no
 * system-bar padding of its own because it sits above the tab bar / mini player (offset it by
 * [LocalBottomInset][app.unchuko.ui.LocalBottomInset]). [enabled] false (a bulk action running) greys it out.
 */
@Composable
fun LibrarySelectionActionBar(
    onPlay: () -> Unit,
    onQueue: () -> Unit,
    onHide: () -> Unit,
    onDelete: () -> Unit,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    /** Shown only when non-null (exactly one item selected): opens that item's long-press menu. */
    onMore: (() -> Unit)? = null,
) {
    val colors = UnchukoTheme.colors
    Row(
        modifier
            .fillMaxWidth()
            .glass(color = colors.glass, alpha = 0.82f, hairlineTop = true)
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .testTag(LibrarySelectionTags.ActionBar),
        horizontalArrangement = Arrangement.SpaceEvenly,
    ) {
        SelectionAction(UIcons.Play, "Play", colors.accent, enabled, onPlay)
        SelectionAction(UIcons.Plus, "Add to queue", colors.accent, enabled, onQueue)
        SelectionAction(UIcons.EyeOff, "Hide", colors.accent, enabled, onHide)
        SelectionAction(UIcons.Trash, "Delete", colors.danger, enabled, onDelete)
        if (onMore != null) SelectionAction(UIcons.More, "More", colors.accent, enabled, onMore)
    }
}

@Composable
internal fun SelectionAction(icon: ImageVector, label: String, tint: Color, enabled: Boolean, onClick: () -> Unit) {
    Column(
        Modifier
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .alpha(if (enabled) 1f else 0.4f)
            .heightIn(min = 48.dp)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(24.dp))
        Text(label, style = UnchukoTheme.type.caption2, color = tint, maxLines = 1)
    }
}

/**
 * Ruling R20 for N items: the same confirmation as single Delete in the Library (one destructive "Delete",
 * which removes the files from the phone, and Cancel), titled "Delete 3 videos?".
 */
@Composable
fun BulkDeleteConfirmDialog(count: Int, kind: MediaKind, onCancel: () -> Unit, onDelete: () -> Unit) {
    val colors = UnchukoTheme.colors
    AlertDialog(
        onDismissRequest = onCancel,
        containerColor = colors.surface,
        title = { Text(bulkDeleteTitle(count, kind), style = UnchukoTheme.type.headline, color = colors.label) },
        text = {
            Text(
                if (count == 1) "This removes the file from your phone." else "This removes the files from your phone.",
                style = UnchukoTheme.type.subhead,
                color = colors.label2,
            )
        },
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

/**
 * Back in selection mode clears the selection instead of leaving the tab. Compose it inside the Library page
 * (after the shell's Tabs BackHandler), so it wins while [enabled].
 */
@Composable
fun SelectionBackHandler(enabled: Boolean, onBack: () -> Unit) {
    BackHandler(enabled = enabled, onBack = onBack)
}
