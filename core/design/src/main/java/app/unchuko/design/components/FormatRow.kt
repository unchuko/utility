package app.unchuko.design.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import app.unchuko.design.UIcons
import app.unchuko.design.UnchukoTheme

@Composable
fun UFormatRow(
    title: String,
    detail: String,
    size: String,
    selected: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    /** Optional caution line under [detail] ("Won't play on this phone"). */
    warning: String? = null,
) {
    val colors = UnchukoTheme.colors

    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(colors.surface)
            .clickable(onClick = onToggle)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Radio button
        Box(
            modifier = Modifier.size(22.dp),
            contentAlignment = Alignment.Center
        ) {
            if (selected) {
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(colors.accent),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = UIcons.Check,
                        contentDescription = "Selected",
                        tint = colors.onAccent,
                        modifier = Modifier.size(14.dp)
                    )
                }
            } else {
                Canvas(modifier = Modifier.size(22.dp)) {
                    drawCircle(
                        color = colors.label3,
                        radius = 11.dp.toPx() - 1.5.dp.toPx(),
                        style = Stroke(width = 1.5.dp.toPx())
                    )
                }
            }
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = title,
                style = UnchukoTheme.type.headline,
                color = colors.label
            )
            Text(
                text = detail,
                style = UnchukoTheme.type.footnote,
                color = colors.label2
            )
            if (warning != null) {
                Text(
                    text = warning,
                    style = UnchukoTheme.type.footnote,
                    color = colors.warning
                )
            }
        }

        Text(
            text = size,
            style = UnchukoTheme.type.subhead,
            color = colors.label2
        )
    }
}
