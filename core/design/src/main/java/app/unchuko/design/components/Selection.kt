package app.unchuko.design.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.unchuko.design.UIcons
import app.unchuko.design.UnchukoTheme
import app.unchuko.design.motion.UMotion

/** Test tags for the selection visuals of [UVideoCard] and [UVideoRow]. */
object SelectionTags {
    const val Indicator = "selection_indicator"
}

/** Alpha of the accent wash over a selected item's artwork. */
internal const val SELECTED_TINT_ALPHA = 0.28f

/**
 * Circle checkmark shown on items while a list is in selection mode: an accent disc with a check when
 * [selected], otherwise an empty ringed circle ([onArtwork] = white ring over a dark wash, for use on images;
 * false = a plain grey ring, for use on the page background). Decorative; the item carries the semantics.
 */
@Composable
fun USelectionCheck(selected: Boolean, modifier: Modifier = Modifier, size: Dp = 24.dp, onArtwork: Boolean = true) {
    val colors = UnchukoTheme.colors
    val reduced = UnchukoTheme.reducedMotion
    val base = modifier.testTag(SelectionTags.Indicator).size(size).clip(CircleShape)
    Box(
        modifier = if (onArtwork) {
            base.background(Color.Black.copy(alpha = 0.25f)).border(2.dp, Color.White, CircleShape)
        } else {
            base.border(2.dp, colors.label3, CircleShape)
        },
        contentAlignment = Alignment.Center,
    ) {
        // The filled check pops in over the empty ring (and fades back out to it).
        AnimatedVisibility(
            visible = selected,
            enter = if (reduced) EnterTransition.None else
                scaleIn(UMotion.enterTween(UMotion.ShortMillis), initialScale = 0.4f) + fadeIn(UMotion.enterTween(UMotion.ShortMillis)),
            exit = if (reduced) ExitTransition.None else
                scaleOut(UMotion.exitTween(UMotion.MicroMillis), targetScale = 0.4f) + fadeOut(UMotion.exitTween(UMotion.MicroMillis)),
        ) {
            Box(Modifier.size(size).clip(CircleShape).background(colors.accent), contentAlignment = Alignment.Center) {
                Icon(UIcons.Check, contentDescription = null, tint = colors.onAccent, modifier = Modifier.size(size * 0.66f))
            }
        }
    }
}

/** TalkBack label for tapping an item in selection mode: what the tap will do to it. */
fun selectionToggleLabel(selected: Boolean): String = if (selected) "Deselect" else "Select"

/** In selection mode an item reads as a checkbox with its selected state; otherwise as a plain button. */
internal fun Modifier.selectionSemantics(selectionMode: Boolean, selected: Boolean): Modifier =
    if (!selectionMode) this else semantics {
        // TalkBack reads a checkbox's state from toggleableState ("checked" / "not checked"), not from selected.
        role = Role.Checkbox
        toggleableState = ToggleableState(selected)
    }
