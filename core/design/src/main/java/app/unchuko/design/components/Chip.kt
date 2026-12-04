package app.unchuko.design.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import app.unchuko.design.Radius
import app.unchuko.design.UnchukoTheme

@Composable
fun UChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = UnchukoTheme.colors
    val (bg, fg) = if (selected) {
        colors.accent to colors.onAccent
    } else {
        colors.fill to colors.label
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(Radius.full))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = UnchukoTheme.type.subheadEmphasized,
            color = fg
        )
    }
}
