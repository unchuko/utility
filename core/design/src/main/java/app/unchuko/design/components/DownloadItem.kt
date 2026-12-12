package app.unchuko.design.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.unchuko.design.UIcons
import app.unchuko.design.UnchukoTheme
import coil3.compose.AsyncImage

enum class ItemState { Downloading, Done, Failed, Queued, Paused }

/**
 * A Downloads row: thumbnail, title, progress and status, and a trailing action ([onAction]: pause/resume, retry,
 * play). The body takes [onClick] / [onLongClick] (null = none). With only [onLongClick] the body has no tap at
 * all (no ripple, no TalkBack "double-tap to activate"): just the long press, labelled [onLongClickLabel].
 *
 * Selection contract (as [UVideoRow]): while [selectionMode] is true a leading [USelectionCheck] shows, the row
 * reads as a checkbox with its [selected] state, a selected row gets the soft accent background, the tap is labelled
 * Select/Deselect, and the trailing action is dimmed and inert (the tap selects instead). Pass a null [onLongClick]
 * while selecting, so the row offers TalkBack one toggle action.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun UDownloadItem(
    title: String,
    status: String,
    state: ItemState,
    progress: Float?,
    thumbnail: Any?,
    onAction: () -> Unit,
    modifier: Modifier = Modifier,
    /** Failed only: false shows an info icon instead of Retry (the failure can't be fixed by retrying). */
    retryable: Boolean = true,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    /** TalkBack label for the tap outside selection mode (e.g. "Play"). */
    onClickLabel: String? = null,
    /** TalkBack label for the long press outside selection mode (e.g. "Select"). */
    onLongClickLabel: String? = null,
    selectionMode: Boolean = false,
    selected: Boolean = false,
) {
    val colors = UnchukoTheme.colors
    val haptics = LocalHapticFeedback.current
    val clicks = when {
        onLongClick != null && onClick == null -> Modifier
            .pointerInput(onLongClick) {
                detectTapGestures(onLongPress = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    onLongClick()
                })
            }
            .semantics(mergeDescendants = true) {
                onLongClick(label = onLongClickLabel) {
                    onLongClick()
                    true
                }
            }
        onLongClick != null -> Modifier.combinedClickable(
            onClick = onClick ?: {},
            onClickLabel = if (selectionMode) selectionToggleLabel(selected) else onClickLabel,
            onLongClick = onLongClick,
            onLongClickLabel = if (selectionMode) selectionToggleLabel(selected) else onLongClickLabel,
        )
        onClick != null -> Modifier.clickable(
            onClickLabel = if (selectionMode) selectionToggleLabel(selected) else onClickLabel,
            onClick = onClick,
        )
        else -> Modifier
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(if (selectionMode && selected) colors.accentSoft else colors.surface)
            .selectionSemantics(selectionMode, selected)
            .then(clicks)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (selectionMode) USelectionCheck(selected, onArtwork = false)
        Box(
            modifier = Modifier
                .size(width = 64.dp, height = 36.dp)
                .clip(RoundedCornerShape(6.dp))
        ) {
            if (thumbnail != null) {
                AsyncImage(
                    model = thumbnail,
                    contentDescription = null,
                    modifier = Modifier.matchParentSize()
                )
            } else {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .background(colors.fill)
                )
            }
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Text(
                text = title,
                style = UnchukoTheme.type.subheadEmphasized,
                color = colors.label,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            if (progress != null && state in listOf(ItemState.Downloading, ItemState.Queued, ItemState.Paused)) {
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp)),
                    color = colors.accent,
                    trackColor = colors.fill,
                    strokeCap = StrokeCap.Round
                )
            }

            Text(
                text = status,
                style = UnchukoTheme.type.footnote,
                color = if (state == ItemState.Failed) colors.danger else colors.label2
            )
        }

        val (actionIcon, actionTint) = when (state) {
            ItemState.Downloading -> UIcons.Pause to colors.label
            ItemState.Paused, ItemState.Queued -> UIcons.Play to colors.label
            ItemState.Done -> UIcons.Check to colors.success
            ItemState.Failed -> if (retryable) UIcons.Retry to colors.danger else UIcons.Info to colors.label2
        }

        Icon(
            imageVector = actionIcon,
            contentDescription = null,
            tint = actionTint,
            modifier = Modifier
                .size(22.dp)
                // While selecting, a tap anywhere on the row (the icon too) selects it.
                .then(if (selectionMode) Modifier.alpha(0.4f) else Modifier.clickable(onClick = onAction))
        )
    }
}
