package app.unchuko.nav

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.tween
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import app.unchuko.design.motion.modalEnter
import app.unchuko.design.motion.modalExit
import app.unchuko.design.motion.sharedAxisXEnter
import app.unchuko.design.motion.sharedAxisXExit

// NavHost motion (transition audit F2). Hierarchy screens move on a shared X axis (350 ms); the player screens
// (video, Now Playing) rise and drop as a vertical modal over a screen that stays put. Every direction, pops
// included, is defined so predictive back (targetSdk 37) scrubs the same motion. Reduced motion: no animation.

/** The pop after a swipe threw the video screen away: a short crossfade, as nothing of the player is left. */
const val SWIPED_AWAY_POP_MS = 200

/** How a destination comes and goes. */
enum class NavMotion { Axis, Modal }

/** Video player and Now Playing are modal; everything else is hierarchy. */
fun navMotionOf(destination: NavDestination?): NavMotion =
    if (destination?.hasRoute<Player>() == true || destination?.hasRoute<NowPlaying>() == true) NavMotion.Modal
    else NavMotion.Axis

private val AnimatedContentTransitionScope<NavBackStackEntry>.toModal
    get() = navMotionOf(targetState.destination) == NavMotion.Modal
private val AnimatedContentTransitionScope<NavBackStackEntry>.fromModal
    get() = navMotionOf(initialState.destination) == NavMotion.Modal

/** Pushed screen: a modal rises; a hierarchy screen slides in from the end. */
fun AnimatedContentTransitionScope<NavBackStackEntry>.navEnter(reduced: Boolean): EnterTransition =
    if (toModal) modalEnter(reduced) else sharedAxisXEnter(forward = true, reduced = reduced)

/** Screen being covered: stays put under a modal (kept until the modal is in); otherwise slides towards the start. */
fun AnimatedContentTransitionScope<NavBackStackEntry>.navExit(reduced: Boolean): ExitTransition = when {
    reduced -> ExitTransition.None
    toModal -> ExitTransition.KeepUntilTransitionsFinished
    else -> sharedAxisXExit(forward = true)
}

/**
 * Screen uncovered by a pop: already in place under a leaving modal (a short fade after a swipe-away
 * ([swipedAway]), as before); otherwise slides back in from the start.
 */
fun AnimatedContentTransitionScope<NavBackStackEntry>.navPopEnter(reduced: Boolean, swipedAway: Boolean): EnterTransition =
    when {
        reduced -> EnterTransition.None
        fromModal && swipedAway && initialState.destination.hasRoute<Player>() -> fadeIn(tween(SWIPED_AWAY_POP_MS))
        fromModal -> EnterTransition.None
        else -> sharedAxisXEnter(forward = false)
    }

/** Popped screen: a modal drops away (a 200 ms fade after a swipe-away); a hierarchy screen slides towards the end. */
fun AnimatedContentTransitionScope<NavBackStackEntry>.navPopExit(reduced: Boolean, swipedAway: Boolean): ExitTransition =
    when {
        reduced -> ExitTransition.None
        swipedAway && initialState.destination.hasRoute<Player>() -> fadeOut(tween(SWIPED_AWAY_POP_MS))
        fromModal -> modalExit()
        else -> sharedAxisXExit(forward = false)
    }
