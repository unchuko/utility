package app.unchuko.design.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import app.unchuko.design.Radius
import app.unchuko.design.Spacing
import app.unchuko.design.UnchukoTheme

@Composable
fun UGroup(
    label: String? = null,
    footer: String? = null,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val colors = UnchukoTheme.colors

    Column(modifier = modifier) {
        if (label != null) {
            Text(
                text = label,
                style = UnchukoTheme.type.footnote,
                color = colors.label2,
                modifier = Modifier.padding(start = 16.dp, bottom = 7.dp)
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(Radius.md))
                .background(colors.surface)
        ) {
            content()
        }

        if (footer != null) {
            Text(
                text = footer,
                style = UnchukoTheme.type.footnote,
                color = colors.label2,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = Spacing.sm)
            )
        }
    }
}

@Composable
fun ColumnScope.USeparator() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(0.5.dp)
            .background(UnchukoTheme.colors.separator)
    )
}
