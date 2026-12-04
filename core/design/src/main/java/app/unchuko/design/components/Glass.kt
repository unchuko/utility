package app.unchuko.design.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.unchuko.design.UnchukoTheme

/**
 * Applies a glass-like appearance with translucent background and optional top hairline.
 *
 * In v1, this modifier applies a translucent background at the specified alpha.
 * Real backdrop blur (blurring content behind the surface) is not implemented in v1
 * and is planned as a future enhancement. On API 31+, RenderEffect can blur content
 * in front of a surface, but Compose does not trivially support backdrop blur of
 * content behind a composable.
 *
 * @param color The base color to apply (typically theme glass or surface color)
 * @param alpha The alpha value for the translucent effect (0.0 to 1.0)
 * @param hairlineTop Whether to add a 0.5dp top border in separator color (default false)
 */
@Composable
fun Modifier.glass(
    color: Color,
    alpha: Float,
    hairlineTop: Boolean = false
): Modifier {
    val colors = UnchukoTheme.colors

    return this
        .background(color.copy(alpha = alpha))
        .then(
            if (hairlineTop) {
                Modifier.border(
                    width = 0.5.dp,
                    color = colors.separator,
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(0.dp)
                )
            } else {
                Modifier
            }
        )
}
