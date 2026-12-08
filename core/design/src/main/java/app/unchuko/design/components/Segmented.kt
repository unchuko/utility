package app.unchuko.design.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.runtime.getValue
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import app.unchuko.design.UnchukoTheme
import app.unchuko.design.motion.UMotion
import app.unchuko.design.motion.orSnap

@Composable
fun USegmented(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = UnchukoTheme.colors
    val reduced = UnchukoTheme.reducedMotion
    // The selected pill slides between segments instead of jumping.
    val pill by animateFloatAsState(
        selectedIndex.toFloat(),
        UMotion.standardTween<Float>(UMotion.MediumMillis).orSnap(reduced),
        label = "segmentPill",
    )
    val pillColor = colors.surface

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(9.dp))
            .background(colors.fill)
            .padding(2.dp)
            .drawBehind {
                val n = options.size
                if (n == 0 || selectedIndex !in options.indices) return@drawBehind
                val w = size.width / n
                val x = if (layoutDirection == LayoutDirection.Rtl) size.width - (pill + 1) * w else pill * w
                drawRoundRect(pillColor, Offset(x, 0f), Size(w, size.height), CornerRadius(7.dp.toPx()))
            },
        horizontalArrangement = Arrangement.spacedBy(0.dp)
    ) {
        options.forEachIndexed { index, option ->
            val isSelected = index == selectedIndex
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(7.dp))
                    .clickable { onSelect(index) }
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = option,
                    style = if (isSelected) UnchukoTheme.type.subheadEmphasized else UnchukoTheme.type.subhead,
                    color = if (isSelected) colors.label else colors.label2
                )
            }
        }
    }
}
