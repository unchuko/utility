package app.unchuko.design.components

import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.unchuko.design.Radius
import app.unchuko.design.UIcons
import app.unchuko.design.UnchukoTheme

/** What the trailing slot of [USearchField] does. */
sealed interface USearchTrailing {
    /** Clipboard icon, always shown (Home: paste a link). */
    data class Paste(val onClick: () -> Unit) : USearchTrailing

    /** ✕-in-circle shown only while there is text; tapping it sets the value to "". */
    data object Clear : USearchTrailing
}

private val TrailingIconSize = 20.dp
private val ClearTouchTarget = 48.dp

@Composable
fun USearchField(
    value: String,
    onValueChange: (String) -> Unit,
    trailing: USearchTrailing,
    modifier: Modifier = Modifier,
    placeholder: String = "Paste a link or search your library",
    leadingIcon: ImageVector = UIcons.Link,
) {
    val colors = UnchukoTheme.colors
    val shape = RoundedCornerShape(Radius.md)

    // background(shape) instead of clip(): the clear button's 48dp touch area may
    // overhang the field vertically and must not be clipped out of hit testing.
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(colors.fill, shape)
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = leadingIcon,
            contentDescription = null,
            tint = colors.label2,
            modifier = Modifier.size(18.dp)
        )

        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            textStyle = UnchukoTheme.type.body.copy(color = colors.label),
            singleLine = trailing is USearchTrailing.Clear,
            modifier = Modifier.weight(1f),
            decorationBox = { innerTextField ->
                if (value.isEmpty()) {
                    Text(
                        text = placeholder,
                        style = UnchukoTheme.type.body,
                        color = colors.label2
                    )
                }
                innerTextField()
            }
        )

        when (trailing) {
            is USearchTrailing.Paste -> Icon(
                imageVector = UIcons.Clipboard,
                contentDescription = "Paste",
                tint = colors.accent,
                modifier = Modifier
                    .size(TrailingIconSize)
                    .clickable(role = Role.Button, onClick = trailing.onClick)
            )
            USearchTrailing.Clear -> if (value.isNotEmpty()) {
                // Keeps the 48dp touch area from reaching over the end of the text.
                Spacer(Modifier.width(6.dp))
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .reportedSize(TrailingIconSize)
                        .size(ClearTouchTarget)
                        .clickable(role = Role.Button, onClickLabel = "Clear") { onValueChange("") }
                ) {
                    Icon(
                        imageVector = UIcons.CloseCircle,
                        contentDescription = "Clear search",
                        tint = colors.label2,
                        modifier = Modifier.size(TrailingIconSize)
                    )
                }
            }
        }
    }
}

/**
 * Lays the content out at its own (larger) size but reports [size] to the parent, so a
 * 48dp touch target sits centred over a 20dp slot without growing the field's height
 * or width when it appears.
 */
private fun Modifier.reportedSize(size: Dp): Modifier = layout { measurable, _ ->
    val placeable = measurable.measure(Constraints())
    val reported = size.roundToPx()
    layout(reported, reported) {
        placeable.place((reported - placeable.width) / 2, (reported - placeable.height) / 2)
    }
}
