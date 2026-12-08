package app.unchuko.design.motion

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedContentTransitionScope.SlideDirection
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.TweenSpec
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.ui.Alignment

/**
 * Motion tokens. Enters decelerate, exits accelerate (and run about 70 % of the enter), on-screen changes use
 * Standard; never linear. Gestures use the springs. Every helper below takes `reduced` (LocalReducedMotion): when
 * true it returns no transition / snap(), so the end state shows on frame 1.
 */
object UMotion {
    /** Small exits (a fade-out under a shared-axis slide). */
    const val MicroMillis = 100

    /** Fade-through: the outgoing content fades out in this... */
    const val FadeThroughOutMillis = 90

    /** ...then the incoming content fades in, starting after [FadeThroughOutMillis]. */
    const val FadeThroughInMillis = 210
    const val ShortMillis = 150
    const val MediumMillis = 250
    const val LongMillis = 350

    /** Chrome (mini player, bars) leaving; enters take [MediumMillis]. */
    const val ContainerExitMillis = 200

    /** Shared-axis X between navigation destinations. */
    const val NavAxisMillis = LongMillis

    /** Shared-axis X between onboarding steps. */
    const val OnboardingAxisMillis = MediumMillis

    val EmphasizedDecelerate: Easing = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
    val EmphasizedAccelerate: Easing = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)
    val Standard: Easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)

    const val ThrowDampingRatio = 0.75f
    const val ThrowStiffness = Spring.StiffnessMediumLow
    const val SettleDampingRatio = 0.8f
    const val SettleStiffness = Spring.StiffnessMedium

    /** A released gesture carrying on (swipe-to-dismiss throw). */
    fun <T> throwSpring(visibilityThreshold: T? = null): SpringSpec<T> =
        spring(ThrowDampingRatio, ThrowStiffness, visibilityThreshold)

    /** A released gesture coming back to rest. */
    fun <T> settleSpring(visibilityThreshold: T? = null): SpringSpec<T> =
        spring(SettleDampingRatio, SettleStiffness, visibilityThreshold)

    fun <T> enterTween(durationMillis: Int = MediumMillis, delayMillis: Int = 0): TweenSpec<T> =
        tween(durationMillis, delayMillis, EmphasizedDecelerate)

    fun <T> exitTween(durationMillis: Int = ContainerExitMillis, delayMillis: Int = 0): TweenSpec<T> =
        tween(durationMillis, delayMillis, EmphasizedAccelerate)

    fun <T> standardTween(durationMillis: Int = ShortMillis, delayMillis: Int = 0): TweenSpec<T> =
        tween(durationMillis, delayMillis, Standard)
}

/** This spec, or snap() when [reduced] (staggers, animate*AsState, Animatable.animateTo). */
fun <T> FiniteAnimationSpec<T>.orSnap(reduced: Boolean): FiniteAnimationSpec<T> = if (reduced) snap() else this

/** Shared-axis X enter: slides in 10 % of the width from the end ([forward]) or start, with a fade. RTL-aware. */
fun AnimatedContentTransitionScope<*>.sharedAxisXEnter(
    forward: Boolean = true,
    durationMillis: Int = UMotion.NavAxisMillis,
    reduced: Boolean = false,
): EnterTransition {
    if (reduced) return EnterTransition.None
    return slideIntoContainer(
        towards = if (forward) SlideDirection.Start else SlideDirection.End,
        animationSpec = UMotion.enterTween(durationMillis),
        initialOffset = { it / 10 },
    ) + fadeIn(UMotion.enterTween(durationMillis))
}

/** Shared-axis X exit, mirroring [sharedAxisXEnter]: slides 10 % the same way while fading out quickly. */
fun AnimatedContentTransitionScope<*>.sharedAxisXExit(
    forward: Boolean = true,
    durationMillis: Int = UMotion.NavAxisMillis,
    reduced: Boolean = false,
): ExitTransition {
    if (reduced) return ExitTransition.None
    return slideOutOfContainer(
        towards = if (forward) SlideDirection.Start else SlideDirection.End,
        animationSpec = UMotion.enterTween(durationMillis),
        targetOffset = { it / 10 },
    ) + fadeOut(UMotion.exitTween(UMotion.MicroMillis))
}

/** [sharedAxisXEnter] with [sharedAxisXExit], for AnimatedContent's transitionSpec. */
fun AnimatedContentTransitionScope<*>.sharedAxisX(
    forward: Boolean = true,
    durationMillis: Int = UMotion.NavAxisMillis,
    reduced: Boolean = false,
): ContentTransform =
    sharedAxisXEnter(forward, durationMillis, reduced) togetherWith sharedAxisXExit(forward, durationMillis, reduced)

/** Modal (player screens) coming up: rises 1/8 of its height with a fade, [UMotion.LongMillis]. */
fun modalEnter(reduced: Boolean = false): EnterTransition {
    if (reduced) return EnterTransition.None
    return slideInVertically(UMotion.enterTween(UMotion.LongMillis)) { it / 8 } +
        fadeIn(UMotion.enterTween(UMotion.LongMillis))
}

/** Modal going down: drops 1/8 of its height with a fade, [UMotion.MediumMillis]. */
fun modalExit(reduced: Boolean = false): ExitTransition {
    if (reduced) return ExitTransition.None
    return slideOutVertically(UMotion.exitTween(UMotion.MediumMillis)) { it / 8 } +
        fadeOut(UMotion.exitTween(UMotion.MediumMillis))
}

/** Fade-through enter (peer content swap): fades in over 210 ms after the 90 ms exit. */
fun fadeThroughEnter(reduced: Boolean = false): EnterTransition {
    if (reduced) return EnterTransition.None
    return fadeIn(UMotion.enterTween(UMotion.FadeThroughInMillis, delayMillis = UMotion.FadeThroughOutMillis))
}

/** Fade-through exit: fades out over 90 ms. */
fun fadeThroughExit(reduced: Boolean = false): ExitTransition {
    if (reduced) return ExitTransition.None
    return fadeOut(UMotion.exitTween(UMotion.FadeThroughOutMillis))
}

/** [fadeThroughEnter] with [fadeThroughExit], for AnimatedContent (add `using SizeTransform(...)` if needed). */
fun fadeThrough(reduced: Boolean = false): ContentTransform =
    fadeThroughEnter(reduced) togetherWith fadeThroughExit(reduced)

/** Chrome appearing (mini player, selection bars): expands from [expandFrom] with a fade, 250 ms. */
fun containerEnter(expandFrom: Alignment.Vertical = Alignment.Bottom, reduced: Boolean = false): EnterTransition {
    if (reduced) return EnterTransition.None
    return expandVertically(UMotion.enterTween(UMotion.MediumMillis), expandFrom) +
        fadeIn(UMotion.enterTween(UMotion.MediumMillis))
}

/** Chrome leaving: shrinks towards [shrinkTowards] with a fade, 200 ms. */
fun containerExit(shrinkTowards: Alignment.Vertical = Alignment.Bottom, reduced: Boolean = false): ExitTransition {
    if (reduced) return ExitTransition.None
    return shrinkVertically(UMotion.exitTween(UMotion.ContainerExitMillis), shrinkTowards) +
        fadeOut(UMotion.exitTween(UMotion.ContainerExitMillis))
}
