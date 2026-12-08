package app.unchuko.design.components

import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Accessibility minimum touch target. */
val MinTouchTarget = 48.dp

/**
 * Grows the rest of the modifier chain (put the clickable after this) to at least [min] in each direction,
 * centred on the content, but reports the content's own size to the parent. A small control gets a full touch
 * target, with matching semantics bounds, without moving anything around it. The content should centre itself
 * (e.g. a Box with Alignment.Center). Compose already widens hit testing for small pointer targets; this also
 * makes the semantics bounds (Accessibility Scanner, TalkBack focus) the full size.
 */
fun Modifier.minimumTouchTarget(min: Dp = MinTouchTarget): Modifier = layout { measurable, constraints ->
    val minPx = min.roundToPx()
    val width = measurable.maxIntrinsicWidth(constraints.maxHeight).coerceIn(constraints.minWidth, constraints.maxWidth)
    val height = measurable.minIntrinsicHeight(width).coerceIn(constraints.minHeight, constraints.maxHeight)
    val placeable = measurable.measure(Constraints.fixed(maxOf(width, minPx), maxOf(height, minPx)))
    layout(width, height) { placeable.place((width - placeable.width) / 2, (height - placeable.height) / 2) }
}
