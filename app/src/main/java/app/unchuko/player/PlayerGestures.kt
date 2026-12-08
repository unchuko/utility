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
/** Touch-and-hold on a side third of the picture plays at this speed while held. */
const val HOLD_SPEED = 2f

/** Snap, never a free scale: past a threshold the zoom flips, otherwise it stays [current]. */
fun zoomAfterPinch(current: VideoZoom, scale: Float): VideoZoom = when {
    scale >= PINCH_FILL_SCALE -> VideoZoom.Fill
    scale <= PINCH_FIT_SCALE -> VideoZoom.Fit
    else -> current
}

/** The brief label after a zoom change. */
fun zoomLabel(zoom: VideoZoom): String = if (zoom == VideoZoom.Fill) "Zoomed to fill" else "Original"

/** Which physical third of the picture a touch is in (screen sides, the same in RTL). */
enum class HoldZone { Left, Middle, Right }

fun holdZone(x: Float, width: Int): HoldZone = when {
    width <= 0 -> HoldZone.Middle
    x < width / 3f -> HoldZone.Left
    x > width * 2f / 3f -> HoldZone.Right
    else -> HoldZone.Middle
}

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
 * - tap → [onTap], two taps → [onDoubleTap] (both as `detectTapGestures` did: cancelled once a parent claims the
 *   pointer, e.g. a vertical swipe);
 * - touch-and-hold (still, single finger) → [onHoldStart] with its [HoldZone]; returning true takes the hold
 *   (consumed until the finger lifts, leaves the picture or the gesture is cancelled, then [onHoldEnd], always
 *   once), false leaves it a plain press that still taps on release, as before;
 * - a second finger before the hold, while [pinchEnabled] → a pinch: everything is consumed until all fingers
 *   lift, [onPinch] gets the finger spread relative to its start on every move. No tap, seek or hold.
 */
suspend fun PointerInputScope.detectStageGestures(
    onTap: (Offset) -> Unit,
    onDoubleTap: (Offset) -> Unit,
    onHoldStart: (HoldZone) -> Boolean,
    onHoldEnd: () -> Unit,
    pinchEnabled: () -> Boolean,
    onPinch: (scale: Float) -> Unit,
) = awaitEachGesture {
    val down = awaitFirstDown()
    val pinch = pinchEnabled()
    var moved = false
    var end = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
        awaitPressEnd(down.id, down.position, pinch) { moved = true }
    }
    if (end == null) {
        // Held still past the long-press timeout.
        if (!moved && onHoldStart(holdZone(down.position.x, size.width))) {
            try {
                holdUntilLifted(down.id)
            } finally {
                onHoldEnd()
            }
            return@awaitEachGesture
        }
        end = awaitPressEnd(down.id, down.position, pinch) { moved = true }
    }
    when (end) {
        PressEnd.Cancelled -> Unit
        is PressEnd.Pinch -> pinchUntilLifted(end.distance, onPinch)
        is PressEnd.Up -> {
            end.change.consume()
            val second = withTimeoutOrNull(viewConfiguration.doubleTapTimeoutMillis) { awaitFirstDown() }
            if (second == null) {
                onTap(end.change.position)
            } else {
                // The second press of a double tap never holds or pinches (as before).
                when (val secondEnd = awaitPressEnd(second.id, second.position, pinch = false) {}) {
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
    start: Offset,
    pinch: Boolean,
    onMoved: () -> Unit,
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
        if ((change.position - start).getDistance() > viewConfiguration.touchSlop) onMoved()
    }
}

/** A taken hold: consumes everything until [id] lifts or leaves the picture (or the gesture is cancelled). */
private suspend fun AwaitPointerEventScope.holdUntilLifted(id: PointerId) {
    while (true) {
        val event = awaitPointerEvent()
        val change = event.changes.firstOrNull { it.id == id } ?: return
        event.changes.forEach { it.consume() }
        if (!change.pressed || change.isOutOfBounds(size, extendedTouchPadding)) return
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
