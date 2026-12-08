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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.unchuko.design.Radius
import app.unchuko.design.UnchukoTheme

enum class UButtonStyle { Primary, Tinted, Plain }

@Composable
fun UButton(
    text: String,
    onClick: () -> Unit,
    style: UButtonStyle = UButtonStyle.Primary,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    /** TalkBack label for what the tap does, when [text] alone doesn't say it (e.g. what "Copy" copies). */
    onClickLabel: String? = null,
) {
    val colors = UnchukoTheme.colors
    val (bg, fg) = when (style) {
        UButtonStyle.Primary -> colors.accent to colors.onAccent
        UButtonStyle.Tinted -> colors.accentSoft to colors.accent
        UButtonStyle.Plain -> Color.Transparent to colors.accent
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(Radius.md))
            .background(bg)
            .clickable(enabled = enabled, onClickLabel = onClickLabel, role = Role.Button, onClick = onClick)
            .alpha(if (enabled) 1f else 0.4f)
            .padding(horizontal = 24.dp, vertical = 15.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            style = UnchukoTheme.type.headline,
            color = fg
        )
    }
}
