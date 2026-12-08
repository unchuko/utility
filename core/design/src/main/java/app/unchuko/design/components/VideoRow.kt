package app.unchuko.design.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.unchuko.design.Radius
import app.unchuko.design.UnchukoTheme
import coil3.compose.AsyncImage

/** Width of the [UVideoRow] thumbnail; its height is 16:9 of this. */
val VideoRowThumbWidth = 96.dp

/**
 * A list row for a video or song: a small 16:9 thumbnail with a source pill, a title (two lines max), a
 * [subtitle] line (e.g. "Channel · 3:05") and a [meta] line (e.g. "MP4 1080p · 120 MB"). Blank lines are
 * left out. The row spans the full width and pads its own content by 16dp at the sides.
 *
 * Selection contract (shared with [UVideoCard]): [onClick] is the tap (open/play, or toggle while selecting);
 * [onLongClick] is the long press (null = none). While [selectionMode] is true a leading circle checkmark
 * ([USelectionCheck]) shows and the row reads as a checkbox; [selected] fills that check and tints the row
 * with the soft accent. Both default to false, which renders the plain row. TalkBack labels as [UVideoCard].
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun UVideoRow(
    title: String,
    subtitle: String,
    meta: String,
    source: String,
    thumbnail: Any?,
    onClick: () -> Unit,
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
    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(if (selectionMode && selected) Modifier.background(colors.accentSoft) else Modifier)
            .selectionSemantics(selectionMode, selected)
            .combinedClickable(
                onClick = onClick,
                onClickLabel = if (selectionMode) selectionToggleLabel(selected) else onClickLabel,
                onLongClick = onLongClick,
                onLongClickLabel = if (selectionMode) selectionToggleLabel(selected) else onLongClickLabel,
            )
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (selectionMode) USelectionCheck(selected, onArtwork = false)
        Box(
            modifier = Modifier
                .width(VideoRowThumbWidth)
                .height(VideoRowThumbWidth * 9f / 16f)
                .clip(RoundedCornerShape(Radius.sm))
                .background(colors.fill),
        ) {
            if (thumbnail != null) {
                AsyncImage(
                    model = thumbnail,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.matchParentSize(),
                )
            }
            if (source.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(4.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(Color.Black.copy(alpha = 0.45f))
                        .padding(horizontal = 5.dp, vertical = 1.dp),
                ) {
                    Text(source, style = UnchukoTheme.type.caption2, color = Color.White, maxLines = 1)
                }
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = UnchukoTheme.type.subheadEmphasized,
                color = colors.label,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    style = UnchukoTheme.type.footnote,
                    color = colors.label2,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (meta.isNotBlank()) {
                Text(
                    text = meta,
                    style = UnchukoTheme.type.caption,
                    color = colors.label2,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
