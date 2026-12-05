package app.unchuko.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.unchuko.appearance.AppIcon
import app.unchuko.design.UIcons
import app.unchuko.design.UnchukoTheme

private val Iris = Color(0xFF5856D6)

/** Tile background per launcher icon (matches res/drawable/ic_launcher_bg_*). */
fun AppIcon.tileBackground(): Brush = when (this) {
    AppIcon.Light -> SolidColor(Color.White)
    AppIcon.Mono -> SolidColor(Color(0xFF1C1C1E))
    AppIcon.Sunset -> Brush.linearGradient(listOf(Color(0xFFFF9500), Color(0xFFFF2D55)))
}

/** Glyph colour per launcher icon: iris on Light, white elsewhere. */
fun AppIcon.glyphColor(): Color = if (this == AppIcon.Light) Iris else Color.White

/**
 * The app icon as drawn in-app (Welcome 112dp, Settings card 52dp, App icon sheet 40dp): [icon]'s background,
 * download glyph at ~46% of the tile, corner radius = size / 4. Light gets a hairline border so it reads on
 * light surfaces.
 */
@Composable
fun AppIconTile(size: Dp, modifier: Modifier = Modifier, icon: AppIcon = AppIcon.Light, elevated: Boolean = false) {
    val shape = RoundedCornerShape(size / 4)
    Box(
        modifier
            .size(size)
            .then(if (elevated) Modifier.shadow(24.dp, shape, ambientColor = Iris, spotColor = Iris) else Modifier)
            .clip(shape)
            .background(icon.tileBackground())
            .then(if (icon == AppIcon.Light) Modifier.border(0.5.dp, UnchukoTheme.colors.separator, shape) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Icon(UIcons.Download, contentDescription = null, tint = icon.glyphColor(), modifier = Modifier.size(size * 0.46f))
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
