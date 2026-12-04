package app.unchuko.player

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

/**
 * Minimize (⌄, swipe down, Back) is only offered when popping the Player route lands on a tab screen, where the
 * mini player shows. Elsewhere (e.g. Hidden items) the video would play invisibly, so those actions close and pause.
 */
fun canMinimize(previousRouteIsTab: Boolean): Boolean = previousRouteIsTab

/** Releasing a swipe-down past this fraction of the screen height minimizes. */
const val MINIMIZE_DRAG_FRACTION = 0.25f
/** A downward fling faster than this minimizes regardless of distance (an upward one this fast cancels). */
const val MINIMIZE_FLING_DP_PER_SEC = 1_000f

/** Release decision for swipe-down-to-minimize: far enough down, or flung down fast; an upward fling cancels. */
fun shouldMinimizeOnRelease(dragPx: Float, heightPx: Float, velocityPxPerSec: Float, density: Float): Boolean {
    if (dragPx <= 0f) return false
    val fling = MINIMIZE_FLING_DP_PER_SEC * density
    if (velocityPxPerSec < -fling) return false
    return dragPx > heightPx * MINIMIZE_DRAG_FRACTION || velocityPxPerSec > fling
}

/**
 * Swipe down anywhere on this element to minimize. Watches in the Initial pass and only claims the gesture (consuming
 * it, so taps, the scrubber and buttons below cancel) once it is past touch slop, downward and mostly vertical, and
 * [canClaim] allows it for the down position (e.g. the info area only when scrolled to the top). Until then children
 * get every event. [offset] follows the finger; release decides via [shouldMinimizeOnRelease] → [onMinimize], else
 * [offset] animates back to 0.
 */
fun Modifier.swipeDownToMinimize(
    enabled: Boolean,
    offset: Animatable<Float, *>,
    scope: CoroutineScope,
    canClaim: (Offset) -> Boolean,
    onMinimize: () -> Unit,
): Modifier = if (!enabled) this else pointerInput(Unit) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        val tracker = VelocityTracker()
        tracker.addPosition(down.uptimeMillis, down.position)
        var total = Offset.Zero
        var claimed = false
        var drag = 0f
        var released = false
        while (true) {
            val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
            if (!change.pressed) {
                released = true
                break
            }
            tracker.addPosition(change.uptimeMillis, change.position)
            val delta = change.positionChange()
            if (!claimed) {
                total += delta
                if (total.getDistance() < viewConfiguration.touchSlop) continue
                // Past slop: ours only if clearly a downward vertical drag; otherwise leave the gesture alone.
                if (total.y <= 0f || abs(total.y) <= abs(total.x) || !canClaim(down.position)) break
                claimed = true
            }
            change.consume()
            drag = (drag + delta.y).coerceAtLeast(0f)
            scope.launch { offset.snapTo(drag) }
        }
        if (!claimed) return@awaitEachGesture
        val velocity = if (released) tracker.calculateVelocity().y else 0f
        if (released && shouldMinimizeOnRelease(drag, size.height.toFloat(), velocity, density)) {
            onMinimize()
        } else {
            scope.launch { offset.animateTo(0f) }
        }
    }
}

/**
 * Leaving the app pauses a video whose picture is on (not music / audio-only) while the video screen is not on
 * top (it applies its own rule) and the activity is not in PiP.
 */
fun shouldPauseOnStop(hasVideoPicture: Boolean, playerOnTop: Boolean, inPip: Boolean): Boolean =
    hasVideoPicture && !playerOnTop && !inPip

/**
 * Always composed by the app shell: applies [shouldPauseOnStop] on the activity's ON_STOP, so a minimized video
 * pauses whether or not the mini player is on screen.
 */
@Composable
fun PauseMinimizedVideoOnStop(playerOnTop: Boolean) {
    val controller: PlayerController = koinInject()
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val lifecycleOwner = LocalLifecycleOwner.current
    val onTop by rememberUpdatedState(playerOnTop)
    DisposableEffect(activity, lifecycleOwner) {
        // The activity's lifecycle: leaving the app counts, navigating inside it doesn't.
        val appLifecycle = (activity as? LifecycleOwner ?: lifecycleOwner).lifecycle
        val observer = LifecycleEventObserver { _, event ->
            if (event != Lifecycle.Event.ON_STOP) return@LifecycleEventObserver
            val item = controller.nowPlaying.value?.item ?: return@LifecycleEventObserver
            val picture = showsMiniVideo(item.kind, controller.video.value.audioOnly)
            if (shouldPauseOnStop(picture, onTop, activity?.isInPictureInPictureMode == true)) controller.pause()
        }
        appLifecycle.addObserver(observer)
        onDispose { appLifecycle.removeObserver(observer) }
    }
}
