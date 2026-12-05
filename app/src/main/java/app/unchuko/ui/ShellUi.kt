package app.unchuko.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.unchuko.data.entities.LibraryItem
import app.unchuko.design.UnchukoTheme
import app.unchuko.design.components.UVideoCard
import app.unchuko.design.components.UVideoRow

/** Height of the bottom overlay (tab bar + mini-player) that tab content must clear. */
val LocalBottomInset = compositionLocalOf { 0.dp }

/** Count of the host activity's ON_RESUME events; gates the Home clipboard check to once per resume. */
val LocalResumeGeneration = compositionLocalOf { 0 }

/** App-wide snackbar host (provided by AppShell). */
val LocalSnackbar = staticCompositionLocalOf { SnackbarHostState() }

/** Large Title header row: title left, trailing action right. */
@Composable
fun LargeTitleHeader(title: String, trailing: @Composable () -> Unit = {}) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(title, style = UnchukoTheme.type.largeTitle, color = UnchukoTheme.colors.label)
        trailing()
    }
}

/** 36dp accentSoft circle with an accent icon (header trailing action). */
@Composable
fun CircleIconButton(icon: ImageVector, contentDescription: String, onClick: () -> Unit) {
    val colors = UnchukoTheme.colors
    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(CircleShape)
            .background(colors.accentSoft)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = contentDescription, tint = colors.accent, modifier = Modifier.size(20.dp))
    }
}

/** Title 3 section title with an optional Subhead accent action ("See all"). */
@Composable
fun SectionHeader(title: String, action: String? = null, onAction: () -> Unit = {}) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(title, style = UnchukoTheme.type.title3, color = UnchukoTheme.colors.label)
        if (action != null) {
            Text(
                action,
                style = UnchukoTheme.type.subhead,
                color = UnchukoTheme.colors.accent,
                modifier = Modifier.clickable(onClick = onAction),
            )
        }
    }
}

/**
 * A library item as a grid card. Selection contract (same for [LibraryRow]): [onClick] = tap, [onLongClick] =
 * long press (null = none); [selectionMode] shows a circle check on the card, [selected] fills it and tints the
 * artwork. Defaults render the plain card.
 */
@Composable
fun LibraryCard(
    item: LibraryItem,
    width: Dp,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    selectionMode: Boolean = false,
    selected: Boolean = false,
    /** TalkBack label for the long-press action (e.g. "Select"). */
    onLongClickLabel: String? = null,
) {
    UVideoCard(
        title = item.title,
        meta = item.cardMeta(),
        duration = formatDuration(item.durationSec),
        source = item.sourceLabel(),
        thumbnail = item.thumbnailUri,
        onClick = onClick,
        width = width,
        onLongClick = onLongClick,
        selectionMode = selectionMode,
        selected = selected,
        onLongClickLabel = onLongClickLabel,
    )
}

/**
 * A library item as a full-width list row: the card's artwork and source pill, the title, "uploader · duration"
 * and "format · size". Selection contract as [LibraryCard]: [selectionMode] shows a leading circle check,
 * [selected] fills it and tints the row.
 */
@Composable
fun LibraryRow(
    item: LibraryItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    selectionMode: Boolean = false,
    selected: Boolean = false,
    /** TalkBack label for the long-press action (e.g. "Select"). */
    onLongClickLabel: String? = null,
) {
    UVideoRow(
        title = item.title,
        subtitle = item.rowSubtitle(),
        meta = item.cardMeta(),
        source = item.sourceLabel(),
        thumbnail = item.thumbnailUri,
        onClick = onClick,
        modifier = modifier,
        onLongClick = onLongClick,
        selectionMode = selectionMode,
        selected = selected,
        onLongClickLabel = onLongClickLabel,
    )
}

/** Non-lazy 2-column grid (gap 14) for use inside a scrolling column. */
@Composable
fun VideoGrid(
    items: List<LibraryItem>,
    onClick: (LibraryItem) -> Unit,
    onLongClick: ((LibraryItem) -> Unit)? = null,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val gap = 14.dp
        val cell = (maxWidth - gap) / 2
        Column(verticalArrangement = Arrangement.spacedBy(gap)) {
            items.chunked(2).forEach { pair ->
                Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                    pair.forEach { item ->
                        LibraryCard(
                            item = item,
                            width = cell,
                            onClick = { onClick(item) },
                            onLongClick = onLongClick?.let { { it(item) } },
                        )
                    }
                }
            }
        }
    }
}
