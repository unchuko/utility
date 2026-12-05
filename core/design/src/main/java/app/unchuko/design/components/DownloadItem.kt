package app.unchuko.design.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.unchuko.design.UIcons
import app.unchuko.design.UnchukoTheme
import coil3.compose.AsyncImage

enum class ItemState { Downloading, Done, Failed, Queued, Paused }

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
) {
    val colors = UnchukoTheme.colors

    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(colors.surface)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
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
                .clickable(onClick = onAction)
        )
    }
}
