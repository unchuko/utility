package app.unchuko.ui

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.animateFloat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import app.unchuko.design.motion.UMotion

// Tab bar + mini player tied to the Tabs destination (transition audit F1): they come and go with that
// destination's own enter/exit transition (so predictive back scrubs them too) instead of on frame 0 of
// a navigation, and the inset the tab pages clear is frozen while the Tabs destination leaves.

/**
 * The shell's bottom chrome (tab bar, mini player), shown only while the Tabs destination is composed. The
 * destination publishes how visible it is ([tieTo]); the chrome reads it in its draw phase ([tabChrome]).
 */
@Stable
class TabChrome {
    private var source by mutableStateOf<State<Float>?>(null)

    /** True while the Tabs destination is composed (shown, entering or leaving). */
    val composed: Boolean get() = source != null

    /** 0 (gone) .. 1 (shown), following the Tabs destination's transition. */
    val fraction: Float get() = source?.value ?: 0f

    /**
     * Called from the Tabs destination's content: ties the chrome to its transition. Enters over [enterMillis]
     * (EmphasizedDecelerate), leaves over 200 ms (EmphasizedAccelerate), at once when [reduced]. Returns true
     * while the destination is leaving, for [frozenWhile].
     */
    @Composable
    fun tieTo(scope: AnimatedVisibilityScope, reduced: Boolean, enterMillis: Int = UMotion.MediumMillis): Boolean {
        val transition = scope.transition
        val visible = transition.targetState == EnterExitState.Visible
        // Reduced: follow the target at once (the NavHost may take a few frames to drop the screen).
        val shown: State<Float> = if (reduced) {
            rememberUpdatedState(if (visible) 1f else 0f)
        } else {
            transition.animateFloat(
                transitionSpec = {
                    if (targetState == EnterExitState.Visible) UMotion.enterTween(enterMillis)
                    else UMotion.exitTween(UMotion.ContainerExitMillis)
                },
                label = "tabChrome",
            ) { if (it == EnterExitState.Visible) 1f else 0f }
        }
        DisposableEffect(this, shown) {
            source = shown
            onDispose { if (source === shown) source = null }
        }
        return !visible
    }
}

/** Fades and drops the chrome with [chrome]'s fraction (draw phase only: no recomposition per frame). */
fun Modifier.tabChrome(chrome: TabChrome): Modifier = graphicsLayer {
    val f = chrome.fraction
    alpha = f
    translationY = (1f - f) * size.height
}

/** [value], except that while [frozen] it keeps the last value it had before freezing. */
@Composable
fun <T> frozenWhile(frozen: Boolean, value: T): T {
    val held = remember { Held(value) }
    if (!frozen) held.value = value
    return held.value
}

private class Held<T>(var value: T)
