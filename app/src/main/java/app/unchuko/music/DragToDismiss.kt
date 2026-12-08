package app.unchuko.music

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.unit.dp
import app.unchuko.design.motion.UMotion
import app.unchuko.player.SWIPE_FLING_DP_PER_SEC
import app.unchuko.player.swipeThrow
import app.unchuko.player.throwOff
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Dragging Now Playing down further than this (or flinging it down) closes it; the same on every screen density. */
val NOW_PLAYING_DISMISS_DRAG = 80.dp

/**
 * Release decision for Now Playing's swipe down. [dragPx] is how far the screen was pulled down (≥ 0). Closes past
 * [NOW_PLAYING_DISMISS_DRAG] or on a downward fling faster than [SWIPE_FLING_DP_PER_SEC], unless flung back up.
 */
fun nowPlayingDismisses(dragPx: Float, velocityPxPerSec: Float, density: Float): Boolean {
    val fling = SWIPE_FLING_DP_PER_SEC * density
    return dragPx > 0f && velocityPxPerSec >= -fling &&
        (dragPx > NOW_PLAYING_DISMISS_DRAG.value * density || velocityPxPerSec > fling)
}

/**
 * Swipe down to close. Runs in the normal pass, so the queue / lyrics lists and the scrubber keep their own drags.
 * [offset] follows the finger downward (draw it with graphicsLayer translationY); on release it either throws the
 * screen off the bottom with the throw spring and then calls [onDismiss] (once, even if the throw is cut short), or
 * settles back with the settle spring. Reduced motion: no throw or settle, it closes / snaps back at once.
 */
fun Modifier.dragToDismiss(
    offset: Animatable<Float, AnimationVector1D>,
    scope: CoroutineScope,
    reduced: Boolean,
    onDismiss: () -> Unit,
): Modifier = pointerInput(reduced) {
    var drag = 0f
    var tracker = VelocityTracker()
    var leaving = false
    fun settle() {
        scope.launch { if (reduced) offset.snapTo(0f) else offset.animateTo(0f, UMotion.settleSpring()) }
    }
    detectVerticalDragGestures(
        onDragStart = {
            drag = 0f
            tracker = VelocityTracker()
        },
        onDragEnd = {
            val velocity = tracker.calculateVelocity().y
            if (leaving || !nowPlayingDismisses(drag, velocity, density)) {
                if (!leaving) settle()
                return@detectVerticalDragGestures
            }
            leaving = true
            if (reduced) {
                onDismiss()
            } else {
                val height = size.height.toFloat()
                scope.launch {
                    try {
                        offset.throwOff(swipeThrow(height, velocity))
                    } finally {
                        onDismiss()
                    }
                }
            }
        },
        onDragCancel = { if (!leaving) settle() },
    ) { change, dy ->
        if (leaving) return@detectVerticalDragGestures
        change.consume()
        tracker.addPosition(change.uptimeMillis, change.position)
        drag = (drag + dy).coerceAtLeast(0f)
        val shown = drag
        scope.launch { offset.snapTo(shown) }
    }
}

/** [action], but only its first call does anything (a close that pops the back stack must pop once). */
@Composable
fun rememberOnce(action: () -> Unit): () -> Unit {
    val current by rememberUpdatedState(action)
    return remember {
        var done = false
        val once: () -> Unit = {
            if (!done) {
                done = true
                current()
            }
        }
        once
    }
}
