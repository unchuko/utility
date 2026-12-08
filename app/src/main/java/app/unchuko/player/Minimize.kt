package app.unchuko.player

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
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
import app.unchuko.design.motion.UMotion
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

/**
 * Minimize (⌄, swipe down, Back) is only offered when popping the Player route lands on a tab screen, where the
 * mini player shows. Elsewhere (e.g. Hidden items) the video would play invisibly, so those actions close and pause.
 */
fun canMinimize(previousRouteIsTab: Boolean): Boolean = previousRouteIsTab

/** Releasing a vertical swipe past this fraction of the screen height triggers its action. */
const val SWIPE_DRAG_FRACTION = 0.25f
/** A vertical fling faster than this triggers its action regardless of distance (a fling back the other way cancels). */
const val SWIPE_FLING_DP_PER_SEC = 1_000f
/** In fullscreen, swipes starting this close to the top/bottom edge are left to the transient system bars. */
const val SWIPE_EDGE_DP = 24

/** Which way a released vertical swipe counted; what it does depends on the screen mode ([reduce]). */
enum class SwipeGesture { None, Up, Down }

/**
 * Release decision. [dragPx] is signed (down > 0). A swipe counts when it went past [SWIPE_DRAG_FRACTION] of
 * [heightPx] or was flung faster than [SWIPE_FLING_DP_PER_SEC] in its direction, and wasn't flung back the other way.
 */
fun swipeGesture(dragPx: Float, heightPx: Float, velocityPxPerSec: Float, density: Float): SwipeGesture {
    val fling = SWIPE_FLING_DP_PER_SEC * density
    fun counts(distance: Float, speed: Float) =
        distance > 0f && speed >= -fling && (distance > heightPx * SWIPE_DRAG_FRACTION || speed > fling)
    return when {
        counts(dragPx, velocityPxPerSec) -> SwipeGesture.Down
        counts(-dragPx, -velocityPxPerSec) -> SwipeGesture.Up
        else -> SwipeGesture.None
    }
}

/** Where a swipe that minimized throws the screen ([targetPx], down > 0) and the speed it starts at. */
data class SwipeThrow(val targetPx: Float, val initialVelocityPxPerSec: Float)

/**
 * A released downward swipe that minimizes keeps going: off the bottom of the [heightPx] tall screen, starting at
 * the finger's speed (a slow release, or one easing back up, starts from rest rather than going up first).
 */
fun swipeThrow(heightPx: Float, velocityPxPerSec: Float): SwipeThrow =
    SwipeThrow(targetPx = heightPx, initialVelocityPxPerSec = velocityPxPerSec.coerceAtLeast(0f))

/**
 * The throw: a slightly underdamped spring that stops as it reaches the bottom (the upper bound), so it takes about
 * 150–190 ms from anywhere on screen and a flick keeps its speed instead of stalling.
 */
private val SwipeThrowSpec = UMotion.throwSpring<Float>()

/** Runs [t] on this offset; returns once the screen is off the bottom. */
suspend fun Animatable<Float, AnimationVector1D>.throwOff(t: SwipeThrow) {
    if (value >= t.targetPx) return
    updateBounds(upperBound = t.targetPx)
    try {
        animateTo(t.targetPx, SwipeThrowSpec, t.initialVelocityPxPerSec)
    } finally {
        updateBounds(lowerBound = null, upperBound = null)
    }
}

/**
 * Vertical swipes anywhere on this element. Watches in the Initial pass and only claims the gesture (consuming it,
 * so taps, the scrubber and buttons below cancel) once it is past touch slop, more vertical than horizontal, and
 * [canClaim] allows that direction for the down position; a second finger before that gives the gesture up (two
 * fingers are the picture's pinch). Until then children get every event. [offset] follows the
 * finger (fully downward, damped upward); on release [onRelease] gets (signed drag, velocity, height) and returns
 * how to leave if the release made the screen leave (minimized), or null, and [offset] animates back to 0. A
 * downward leave first throws [offset] off the bottom ([swipeThrow]), then runs the returned action.
 */
fun Modifier.verticalSwipes(
    enabled: Boolean,
    offset: Animatable<Float, AnimationVector1D>,
    scope: CoroutineScope,
    canClaim: (down: Offset, downward: Boolean) -> Boolean,
    onRelease: (dragPx: Float, velocityPxPerSec: Float, heightPx: Float) -> (() -> Unit)?,
): Modifier = if (!enabled) this else pointerInput(Unit) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        val tracker = VelocityTracker()
        tracker.addPosition(down.uptimeMillis, down.position)
        var total = Offset.Zero
        var downward: Boolean? = null
        var drag = 0f
        var released = false
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            // A second finger before the swipe is claimed: a pinch (the picture's zoom), never a swipe.
            if (downward == null && event.changes.count { it.pressed } > 1) break
            val change = event.changes.firstOrNull { it.id == down.id } ?: break
            if (!change.pressed) {
                released = true
                break
            }
            tracker.addPosition(change.uptimeMillis, change.position)
            val delta = change.positionChange()
            if (downward == null) {
                total += delta
                if (total.getDistance() < viewConfiguration.touchSlop) continue
                // Past slop: ours only if clearly vertical and allowed here; otherwise leave the gesture alone.
                val isDown = total.y > 0f
                if (abs(total.y) <= abs(total.x) || !canClaim(down.position, isDown)) break
                downward = isDown
            }
            change.consume()
            drag = if (downward == true) (drag + delta.y).coerceAtLeast(0f) else (drag + delta.y).coerceAtMost(0f)
            val shown = if (drag > 0f) drag else drag * 0.3f
            scope.launch { offset.snapTo(shown) }
        }
        if (downward == null) return@awaitEachGesture
        val velocity = if (released) tracker.calculateVelocity().y else 0f
        val height = size.height.toFloat()
        val leave = if (released) onRelease(drag, velocity, height) else null
        scope.launch {
            if (leave == null) {
                offset.animateTo(0f)
            } else {
                // One continuous throw: the hand-off (nav pop, mini player) waits until the screen is off the bottom,
                // and runs even if the throw is cut short, so the screen is never left on its way out.
                try {
                    if (drag > 0f) {
                        offset.throwOff(swipeThrow(height, velocity))
                        // The window may have grown meanwhile (unfold, resize): end below its live bottom.
                        val live = size.height.toFloat()
                        if (offset.value < live) offset.snapTo(live)
                    }
                } finally {
                    leave()
                }
            }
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
