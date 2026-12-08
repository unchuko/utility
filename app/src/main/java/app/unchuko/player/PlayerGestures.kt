package app.unchuko.player

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.isOutOfBounds
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import kotlin.math.min
import kotlin.math.roundToInt

/** How the picture sits in the stage: [Fit] shows all of it (letterboxed), [Fill] crops it to cover the stage. */
enum class VideoZoom { Fit, Fill }

/** A pinch spreading the fingers this much (relative to where they started) zooms to [VideoZoom.Fill]... */
const val PINCH_FILL_SCALE = 1.12f
/** ...and one closing them this much goes back to [VideoZoom.Fit]. In between, the zoom stays as it is. */
const val PINCH_FIT_SCALE = 0.88f

/** Snap, never a free scale: past a threshold the zoom flips, otherwise it stays [current]. */
fun zoomAfterPinch(current: VideoZoom, scale: Float): VideoZoom = when {
    scale >= PINCH_FILL_SCALE -> VideoZoom.Fill
    scale <= PINCH_FIT_SCALE -> VideoZoom.Fit
    else -> current
}

/** The brief label after a zoom change. */
fun zoomLabel(zoom: VideoZoom): String = if (zoom == VideoZoom.Fill) "Zoomed to fill" else "Original"

/** The picture's size in a [maxWidth] x [maxHeight] stage: inside it ([VideoZoom.Fit]) or covering it ([VideoZoom.Fill]). */
fun videoFrameSize(maxWidth: Int, maxHeight: Int, aspect: Float, zoom: VideoZoom): IntSize {
    if (aspect <= 0f || maxWidth <= 0 || maxHeight <= 0) return IntSize(maxWidth.coerceAtLeast(0), maxHeight.coerceAtLeast(0))
    val heightAtFullWidth = maxWidth / aspect
    val fullWidth = if (zoom == VideoZoom.Fit) heightAtFullWidth <= maxHeight else heightAtFullWidth >= maxHeight
    return if (fullWidth) {
        IntSize(maxWidth, heightAtFullWidth.roundToInt())
    } else {
        IntSize((maxHeight * aspect).roundToInt(), maxHeight)
    }
}

/**
 * Lays the picture out at [videoFrameSize], centred. A filled picture is larger than the stage: it reports the
 * stage's size and overflows evenly on both sides (the stage clips it).
 */
fun Modifier.videoFrame(aspect: Float, zoom: VideoZoom): Modifier = layout { measurable, constraints ->
    if (!constraints.hasBoundedWidth || !constraints.hasBoundedHeight) {
        val placeable = measurable.measure(constraints)
        return@layout layout(placeable.width, placeable.height) { placeable.place(0, 0) }
    }
    val frame = videoFrameSize(constraints.maxWidth, constraints.maxHeight, aspect, zoom)
    val placeable = measurable.measure(Constraints.fixed(frame.width, frame.height))
    val width = min(frame.width, constraints.maxWidth)
    val height = min(frame.height, constraints.maxHeight)
    layout(width, height) { placeable.place((width - frame.width) / 2, (height - frame.height) / 2) }
}

private sealed interface PressEnd {
    data class Up(val change: PointerInputChange) : PressEnd
    data object Cancelled : PressEnd
    /** A second finger came down: [distance] between the first two. */
    data class Pinch(val distance: Float) : PressEnd
}

/**
 * The picture's gestures in one detector, so they never fight:
 * - tap → [onTap], two taps → [onDoubleTap] (as `detectTapGestures` did: cancelled once a parent claims the
 *   pointer, e.g. a vertical swipe);
 * - a second finger, while [pinchEnabled] → a pinch: everything is consumed until all fingers
 *   lift, [onPinch] gets the finger spread relative to its start on every move. No tap or seek.
 */
suspend fun PointerInputScope.detectStageGestures(
    onTap: (Offset) -> Unit,
    onDoubleTap: (Offset) -> Unit,
    pinchEnabled: () -> Boolean,
    onPinch: (scale: Float) -> Unit,
) = awaitEachGesture {
    val down = awaitFirstDown()
    val pinch = pinchEnabled()
    when (val end = awaitPressEnd(down.id, pinch)) {
        PressEnd.Cancelled -> Unit
        is PressEnd.Pinch -> pinchUntilLifted(end.distance, onPinch)
        is PressEnd.Up -> {
            end.change.consume()
            val second = withTimeoutOrNull(viewConfiguration.doubleTapTimeoutMillis) { awaitFirstDown() }
            if (second == null) {
                onTap(end.change.position)
            } else {
                // The second press of a double tap never pinches (as before).
                when (val secondEnd = awaitPressEnd(second.id, pinch = false)) {
                    is PressEnd.Up -> {
                        secondEnd.change.consume()
                        onDoubleTap(secondEnd.change.position)
                    }
                    else -> onTap(end.change.position)
                }
            }
        }
    }
}

/** Waits for [id] to lift ([PressEnd.Up]), be claimed / leave the picture ([PressEnd.Cancelled]) or, if [pinch], a second finger. */
private suspend fun AwaitPointerEventScope.awaitPressEnd(
    id: PointerId,
    pinch: Boolean,
): PressEnd {
    while (true) {
        val event = awaitPointerEvent()
        if (event.changes.any { it.isConsumed }) return PressEnd.Cancelled
        val pressed = event.changes.filter { it.pressed }
        if (pinch && pressed.size >= 2) {
            event.changes.forEach { it.consume() }
            return PressEnd.Pinch((pressed[0].position - pressed[1].position).getDistance())
        }
        val change = event.changes.firstOrNull { it.id == id } ?: return PressEnd.Cancelled
        if (change.isOutOfBounds(size, extendedTouchPadding)) return PressEnd.Cancelled
        if (!change.pressed) return PressEnd.Up(change)
    }
}

private suspend fun AwaitPointerEventScope.pinchUntilLifted(startDistance: Float, onPinch: (Float) -> Unit) {
    var start = startDistance
    while (true) {
        val event = awaitPointerEvent()
        val pressed = event.changes.filter { it.pressed }
        event.changes.forEach { it.consume() }
        if (pressed.isEmpty()) return
        if (pressed.size < 2) continue
        val distance = (pressed[0].position - pressed[1].position).getDistance()
        if (start <= 0f) start = distance else onPinch(distance / start)
    }
}
