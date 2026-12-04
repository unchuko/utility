package app.unchuko.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.unchuko.design.UIcons

val AppIconGradient = Brush.linearGradient(listOf(Color(0xFF5856D6), Color(0xFFE8457A)))

/**
 * The app icon as drawn in-app (Welcome 112dp, Settings card 52dp): 5856D6→E8457A gradient, white download
 * glyph at ~46% of the tile, corner radius = size / 4.
 */
@Composable
fun AppIconTile(size: Dp, modifier: Modifier = Modifier, elevated: Boolean = false) {
    val shape = RoundedCornerShape(size / 4)
    Box(
        modifier
            .size(size)
            .then(if (elevated) Modifier.shadow(24.dp, shape, ambientColor = Color(0xFF5856D6), spotColor = Color(0xFF5856D6)) else Modifier)
            .clip(shape)
            .background(AppIconGradient),
        contentAlignment = Alignment.Center,
    ) {
        Icon(UIcons.Download, contentDescription = null, tint = Color.White, modifier = Modifier.size(size * 0.46f))
    }
}

/** 44dp coloured tile with a white icon (Welcome feature rows). */
@Composable
fun FeatureTile(icon: androidx.compose.ui.graphics.vector.ImageVector, color: Color, size: Dp = 44.dp) {
    Box(
        Modifier.size(size).clip(RoundedCornerShape(12.dp)).background(color),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(size * 0.5f))
    }
}
