package app.unchuko.design.motion

import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.grid.LazyGridItemScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.IntOffset

/**
 * Lazy list rows: fade in 150 ms, fade out 100 ms, move with the throw spring (MediumLow). Reduced motion: no
 * animation at all, rows appear, leave and move in place. Only for items with stable keys.
 */
fun LazyItemScope.listItemMotion(reduced: Boolean): Modifier =
    if (reduced) {
        Modifier.animateItem(fadeInSpec = null, placementSpec = null, fadeOutSpec = null)
    } else {
        Modifier.animateItem(
            fadeInSpec = UMotion.standardTween(UMotion.ShortMillis),
            placementSpec = UMotion.throwSpring(IntOffset.VisibilityThreshold),
            fadeOutSpec = UMotion.standardTween(UMotion.MicroMillis),
        )
    }

/** [listItemMotion] for lazy grid cells. */
fun LazyGridItemScope.gridItemMotion(reduced: Boolean): Modifier =
    if (reduced) {
        Modifier.animateItem(fadeInSpec = null, placementSpec = null, fadeOutSpec = null)
    } else {
        Modifier.animateItem(
            fadeInSpec = UMotion.standardTween(UMotion.ShortMillis),
            placementSpec = UMotion.throwSpring(IntOffset.VisibilityThreshold),
            fadeOutSpec = UMotion.standardTween(UMotion.MicroMillis),
        )
    }
