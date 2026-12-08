package app.unchuko.design.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.unchuko.design.UnchukoTheme
import app.unchuko.design.motion.UMotion

@Composable
fun UToggle(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = UnchukoTheme.colors
    val trackColor by animateColorAsState(
        targetValue = if (checked) colors.success else colors.fill,
        animationSpec = UMotion.standardTween(UMotion.ShortMillis),
        label = "track",
    )
    val knobOffset by animateDpAsState(targetValue = if (checked) 20.dp else 2.dp, label = "knob")

    Box(
        modifier = modifier
            .size(width = 51.dp, height = 31.dp)
            .clip(RoundedCornerShape(15.5.dp))
            .background(trackColor)
            .clickable { onCheckedChange(!checked) },
        contentAlignment = Alignment.CenterStart
    ) {
        Box(
            modifier = Modifier
                .padding(start = knobOffset)
                .size(27.dp)
                .shadow(elevation = 6.dp, shape = RoundedCornerShape(13.5.dp), ambientColor = Color.Black.copy(alpha = 0.18f))
                .clip(RoundedCornerShape(13.5.dp))
                .background(Color.White)
        )
    }
}
