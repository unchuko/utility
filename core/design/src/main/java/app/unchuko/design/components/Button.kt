package app.unchuko.design.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.unchuko.design.Radius
import app.unchuko.design.UnchukoTheme
import app.unchuko.design.contrastRatio
import app.unchuko.design.motion.LocalReducedMotion
import app.unchuko.design.motion.UMotion
import app.unchuko.design.motion.orSnap

/**
 * - [Primary]: accent fill, onAccent text.
 * - [Tinted]: accentSoft fill, accent text.
 * - [Plain]: no fill, accent text.
 * - [Glass]: for a button on imagery (Now Playing's cover-tinted gradient): smoked, frosted fill, hairline rim,
 *   white text. The smoke is only as dark as the backdrop needs for white text to keep 4.5:1
 *   ([UButtonDefaults.glassScrimAlpha]).
 */
enum class UButtonStyle { Primary, Tinted, Plain, Glass }

/** Shape, sizing, press and glass values behind [UButton]. */
object UButtonDefaults {
    /** Scale while pressed (none when reduced motion is on). */
    const val PressedScale = 0.97f

    /** Alpha while pressed. */
    const val PressedAlpha = 0.86f

    /** Gap between the leading icon and the text. */
    val IconGap: Dp = 8.dp

    /** Default (rounded-rect) padding: 15 + 22 + 15 = 52dp tall. */
    val Padding = PaddingValues(horizontal = 24.dp, vertical = 15.dp)

    /** Pill padding: 13 + 22 + 13 = 48dp, a lighter secondary action. */
    val PillPadding = PaddingValues(horizontal = 22.dp, vertical = 13.dp)

    /** Pill padding with a leading icon: less room on the icon side so icon + text look optically centred. */
    val PillPaddingWithIcon = PaddingValues(start = 18.dp, end = 22.dp, top = 13.dp, bottom = 13.dp)

    /** Lightest smoke the glass uses, so it still reads as a surface over a dark backdrop. */
    const val GlassMinScrim = 0.18f

    /** White sheen over the smoke (the frost). */
    const val GlassSheenAlpha = 0.10f

    /** Hairline rim alpha (white). */
    const val GlassRimAlpha = 0.28f

    /** Text and icon colour on glass. */
    val GlassContent: Color = Color.White

    /** Assumed backdrop when none is given: the worst case for white text. */
    val GlassWorstCaseBackdrop: Color = Color.White

    fun cornerRadius(pill: Boolean): Dp = if (pill) Radius.full else Radius.md

    fun shape(pill: Boolean): Shape = RoundedCornerShape(cornerRadius(pill))

    /** Scale to draw at. Only pills opt in; [reduced] (LocalReducedMotion) keeps it at 1 so nothing moves. */
    fun pressScale(pressed: Boolean, reduced: Boolean, pill: Boolean): Float =
        if (pill && pressed && !reduced) PressedScale else 1f

    /** Alpha to draw at while pressed. Only pills opt in. */
    fun pressAlpha(pressed: Boolean, pill: Boolean): Float = if (pill && pressed) PressedAlpha else 1f

    /** The glass's resting colour over [backdrop]: smoke at [scrimAlpha], then the white sheen. */
    fun glassComposite(backdrop: Color, scrimAlpha: Float): Color =
        Color.White.copy(alpha = GlassSheenAlpha)
            .compositeOver(Color.Black.copy(alpha = scrimAlpha).compositeOver(backdrop.copy(alpha = 1f)))

    /**
     * The least smoke (from [GlassMinScrim], in 2 % steps) for which [GlassContent] on [glassComposite] reaches
     * [minContrast]. An unspecified backdrop is treated as [GlassWorstCaseBackdrop].
     */
    fun glassScrimAlpha(backdrop: Color, minContrast: Double = 4.5): Float {
        val behind = resolveBackdrop(backdrop)
        var step = 0
        while (true) {
            val alpha = (GlassMinScrim + step * 0.02f).coerceAtMost(1f)
            if (alpha >= 1f || contrastRatio(GlassContent, glassComposite(behind, alpha)) >= minContrast) return alpha
            step++
        }
    }

    /** [GlassContent] against the glass over [backdrop]. */
    fun glassContrast(backdrop: Color): Double {
        val behind = resolveBackdrop(backdrop)
        return contrastRatio(GlassContent, glassComposite(behind, glassScrimAlpha(behind)))
    }

    private fun resolveBackdrop(backdrop: Color): Color =
        if (backdrop == Color.Unspecified) GlassWorstCaseBackdrop else backdrop
}

/** Test tag on the leading icon. */
const val UButtonLeadingIconTag = "UButton.leadingIcon"

@Composable
fun UButton(
    text: String,
    onClick: () -> Unit,
    style: UButtonStyle = UButtonStyle.Primary,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    /** TalkBack label for what the tap does, when [text] alone doesn't say it (e.g. what "Copy" copies). */
    onClickLabel: String? = null,
    /** Decorative icon before the text (after it in RTL), tinted like the text; TalkBack reads only [text]. */
    leadingIcon: ImageVector? = null,
    /** Fully rounded ends instead of the default [Radius.md] corners; at least 48dp tall. */
    pill: Boolean = false,
    /** [UButtonStyle.Glass] only: the colour behind the button, so the smoke is only as dark as needed. */
    backdrop: Color = Color.Unspecified,
) {
    val colors = UnchukoTheme.colors
    val shape = UButtonDefaults.shape(pill)
    val (bg, fg) = when (style) {
        UButtonStyle.Primary -> colors.accent to colors.onAccent
        UButtonStyle.Tinted -> colors.accentSoft to colors.accent
        UButtonStyle.Plain -> Color.Transparent to colors.accent
        UButtonStyle.Glass -> {
            val behind = if (backdrop == Color.Unspecified) UButtonDefaults.GlassWorstCaseBackdrop else backdrop
            UButtonDefaults.glassComposite(behind, UButtonDefaults.glassScrimAlpha(behind)) to
                UButtonDefaults.GlassContent
        }
    }

    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val reduced = LocalReducedMotion.current
    val scale by animateFloatAsState(
        targetValue = UButtonDefaults.pressScale(pressed, reduced, pill),
        animationSpec = UMotion.standardTween<Float>(UMotion.MicroMillis).orSnap(reduced),
        label = "UButtonScale",
    )
    val pressAlpha by animateFloatAsState(
        targetValue = UButtonDefaults.pressAlpha(pressed, pill),
        animationSpec = UMotion.standardTween<Float>(UMotion.MicroMillis).orSnap(reduced),
        label = "UButtonAlpha",
    )

    val padding = when {
        !pill -> UButtonDefaults.Padding
        leadingIcon != null -> UButtonDefaults.PillPaddingWithIcon
        else -> UButtonDefaults.PillPadding
    }

    Box(
        modifier = modifier
            // Press feedback is opt-in (pills only); other buttons keep their exact old modifier chain.
            .then(
                if (pill) {
                    Modifier
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                            alpha = pressAlpha
                        }
                        .heightIn(min = MinTouchTarget)
                } else {
                    Modifier
                }
            )
            .clip(shape)
            .background(bg)
            .then(
                if (style == UButtonStyle.Glass) {
                    Modifier.border(1.dp, Color.White.copy(alpha = UButtonDefaults.GlassRimAlpha), shape)
                } else {
                    Modifier
                }
            )
            .clickable(
                interactionSource = interaction,
                indication = LocalIndication.current,
                enabled = enabled,
                onClickLabel = onClickLabel,
                role = Role.Button,
                onClick = onClick,
            )
            .alpha(if (enabled) 1f else 0.4f)
            .padding(padding),
        contentAlignment = Alignment.Center
    ) {
        val textStyle = UnchukoTheme.type.headline
        if (leadingIcon == null) {
            Text(
                text = text,
                style = textStyle,
                color = fg
            )
        } else {
            // Sized from the text, so it grows with font scale: a touch over the font size (19dp at 1x).
            val iconSize = with(LocalDensity.current) { (textStyle.fontSize * 1.12f).toDp() }
            Row(
                horizontalArrangement = Arrangement.spacedBy(UButtonDefaults.IconGap),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = leadingIcon,
                    contentDescription = null,
                    tint = fg,
                    modifier = Modifier.size(iconSize).testTag(UButtonLeadingIconTag),
                )
                Text(
                    text = text,
                    style = textStyle,
                    color = fg,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f, fill = false),
                )
            }
        }
    }
}
