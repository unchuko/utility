package app.unchuko.design.components

import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.unchuko.design.Radius
import app.unchuko.design.UnchukoTheme
import coil3.compose.AsyncImage

/**
 * A video card: 16:9 artwork with a source pill and duration badge, a two-line title and a meta line.
 *
 * Selection contract (shared with [UVideoRow]): [onClick] is the tap (open/play, or toggle while selecting);
 * [onLongClick] is the long press (null = none). While [selectionMode] is true a circle checkmark
 * ([USelectionCheck]) shows on the artwork's top-end corner and the item reads as a checkbox; [selected] fills
 * that check and washes the artwork with the accent. Both default to false, which renders the plain card.
 * In selection mode TalkBack labels the tap and the long press "Select" / "Deselect" ([selectionToggleLabel]);
 * outside it they use [onClickLabel] / [onLongClickLabel].
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun UVideoCard(
    title: String,
    meta: String,
    duration: String,
    source: String,
    thumbnail: Any?,
    onClick: () -> Unit,
    width: Dp = 172.dp,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    selectionMode: Boolean = false,
    selected: Boolean = false,
    /** TalkBack label for the long-press action (e.g. "Select"). */
    onLongClickLabel: String? = null,
    /** TalkBack label for the tap outside selection mode (e.g. "Play"); in selection mode it's Select/Deselect. */
    onClickLabel: String? = null,
) {
    val colors = UnchukoTheme.colors

    Column(
        modifier = modifier
            .width(width)
            .selectionSemantics(selectionMode, selected)
            .combinedClickable(
                onClick = onClick,
                onClickLabel = if (selectionMode) selectionToggleLabel(selected) else onClickLabel,
                onLongClick = onLongClick,
                onLongClickLabel = if (selectionMode) selectionToggleLabel(selected) else onLongClickLabel,
            ),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(width * 9f / 16f)
                .clip(RoundedCornerShape(Radius.md))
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

            // Source pill
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color.Black.copy(alpha = 0.45f))
                    .padding(horizontal = 7.dp, vertical = 2.dp)
            ) {
                Text(
                    text = source,
                    style = UnchukoTheme.type.caption2,
                    color = Color.White
                )
            }

            // Duration badge
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(6.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color.Black.copy(alpha = 0.70f))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Text(
                    text = duration,
                    style = UnchukoTheme.type.caption,
                    color = Color.White
                )
            }

            if (selectionMode && selected) {
                Box(Modifier.matchParentSize().background(colors.accent.copy(alpha = SELECTED_TINT_ALPHA)))
            }
            if (selectionMode) {
                USelectionCheck(selected, Modifier.align(Alignment.TopEnd).padding(6.dp))
            }
        }

        Text(
            text = title,
            style = UnchukoTheme.type.subheadEmphasized,
            color = colors.label,
            // Fixed two-line title and one-line meta: every card has the same height, so a LazyRow of cards
            // doesn't change height (and shift the sections below) as cards scroll in and out.
            maxLines = 2,
            minLines = 2,
            overflow = TextOverflow.Ellipsis
        )

        Text(
            text = meta,
            style = UnchukoTheme.type.footnote,
            color = colors.label2,
            maxLines = 1,
            minLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
