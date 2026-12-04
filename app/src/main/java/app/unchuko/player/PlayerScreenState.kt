package app.unchuko.player

/**
 * The video screen's mode as ONE value (replaces the old independent flags). [reduce] is the only place that
 * changes it; the screen runs the returned [PlayerEffect]s. Window state (orientation, system bars, auto-PiP) is
 * level-triggered, so it is derived from the state with [orientationFor] / [barsHidden] / [autoPipEligible] and
 * re-applied whenever the inputs change (rotation, video size known, ownership), not emitted as one-shot effects.
 */
sealed interface PlayerMode {
    /** On screen and taking gestures. */
    sealed interface Active : PlayerMode

    /** [holdPortrait]: left fullscreen (wide video) — portrait is forced until the phone is held upright. */
    data class Normal(val holdPortrait: Boolean = false) : Active

    /** ⛶ / swipe up: landscape locked for wide video (portrait for vertical), bars hidden. */
    data object Fullscreen : Active

    /** Going away (exit animation running): gestures ignored; [last] keeps the window as it was until dispose. */
    sealed interface Leaving : PlayerMode {
        val last: Active
    }

    /** ⌄ / swipe down / Back with the mini player below: keeps playing there; dispose must not pause. */
    data class Minimizing(override val last: Active) : Leaving

    /** ✕ / Back without the mini player: dispose pauses. */
    data class Closing(override val last: Active) : Leaving

    /** "Audio": playback continues in Now Playing; dispose, app stop and PiP dismissal must not pause. */
    data class HandedOffToAudio(override val last: Active) : Leaving
}

/** [inPip]: the activity is in picture-in-picture (from the PiP-changed callback). */
data class PlayerScreenState(val mode: PlayerMode = PlayerMode.Normal(), val inPip: Boolean = false)

sealed interface PlayerEvent {
    data object ToggleFullscreen : PlayerEvent
    data object SwipeUp : PlayerEvent
    data object SwipeDown : PlayerEvent
    data object Back : PlayerEvent
    data object MinimizeButton : PlayerEvent
    data object CloseButton : PlayerEvent
    data object AudioTile : PlayerEvent

    /** The orientation sensor reports the phone upright (ends a portrait hold). */
    data object DeviceUpright : PlayerEvent

    /** [appStarted]: the activity is still at least STARTED (PiP expanded back, not dismissed). */
    data class PipChanged(val inPip: Boolean, val appStarted: Boolean) : PlayerEvent

    /** The activity's ON_STOP; [inPip] is the activity's live PiP flag at that moment. */
    data class AppStopped(val inPip: Boolean) : PlayerEvent
}

/**
 * Inputs the screen observes but does not own. [landscape]: the player's layout is wider than tall; [sideways]: the
 * configuration is landscape (Back uses it). [isPlaying] means playing and not ended.
 */
data class PlayerContext(
    val canMinimize: Boolean,
    val vertical: Boolean = false,
    val landscape: Boolean = false,
    val sideways: Boolean = false,
    val isPlaying: Boolean = false,
    val audioOnly: Boolean = false,
)

sealed interface PlayerEffect {
    /** Leave via the nav pop; the video continues in the mini player. */
    data object Minimize : PlayerEffect

    /** Leave via the nav pop; dispose pauses. */
    data object Close : PlayerEffect
    data object Pause : PlayerEffect
    data object HandOffToAudio : PlayerEffect

    /** Applied at once (not next frame): Home during any exit animation must not enter PiP. */
    data class AutoPipEligible(val eligible: Boolean) : PlayerEffect
}

data class Transition(val state: PlayerScreenState, val effects: List<PlayerEffect> = emptyList())

/** Pure transition function: the whole screen mode logic. */
fun reduce(state: PlayerScreenState, event: PlayerEvent, ctx: PlayerContext): Transition {
    val mode = state.mode
    fun to(m: PlayerMode, vararg effects: PlayerEffect) = Transition(state.copy(mode = m), effects.toList())
    val stay = Transition(state)
    // Lifecycle / sensor events apply in every mode.
    when (event) {
        is PlayerEvent.AppStopped ->
            return if (mode !is PlayerMode.HandedOffToAudio && !event.inPip) Transition(state, listOf(PlayerEffect.Pause)) else stay
        is PlayerEvent.PipChanged -> {
            val next = state.copy(inPip = event.inPip)
            // PiP window dismissed (the app is no longer started): pause.
            val pause = !event.inPip && !event.appStarted && mode !is PlayerMode.HandedOffToAudio
            return Transition(next, if (pause) listOf(PlayerEffect.Pause) else emptyList())
        }
        PlayerEvent.DeviceUpright -> return to(
            when (mode) {
                is PlayerMode.Normal -> mode.copy(holdPortrait = false)
                is PlayerMode.Minimizing -> mode.copy(last = mode.last.upright())
                is PlayerMode.Closing -> mode.copy(last = mode.last.upright())
                is PlayerMode.HandedOffToAudio -> mode.copy(last = mode.last.upright())
                PlayerMode.Fullscreen -> mode
            },
        )
        else -> Unit
    }
    // Going away: every gesture and button is ignored.
    if (mode !is PlayerMode.Active) return stay
    val fullscreen = fullscreenUi(state, ctx)
    val exitFullscreen = PlayerMode.Normal(holdPortrait = !ctx.vertical)
    fun leave() = if (ctx.canMinimize) {
        to(PlayerMode.Minimizing(mode), PlayerEffect.AutoPipEligible(false), PlayerEffect.Minimize)
    } else {
        to(PlayerMode.Closing(mode), PlayerEffect.AutoPipEligible(false), PlayerEffect.Close)
    }
    return when (event) {
        PlayerEvent.ToggleFullscreen -> to(if (fullscreen) exitFullscreen else PlayerMode.Fullscreen)
        PlayerEvent.SwipeUp -> if (fullscreen) stay else to(PlayerMode.Fullscreen)
        PlayerEvent.SwipeDown -> when {
            fullscreen -> to(exitFullscreen)
            ctx.canMinimize -> leave()
            else -> stay
        }
        // Back from fullscreen (⛶ or rotated) only leaves fullscreen; in PiP it leaves the screen.
        PlayerEvent.Back -> if (!state.inPip && (mode is PlayerMode.Fullscreen || ctx.sideways)) to(exitFullscreen) else leave()
        PlayerEvent.MinimizeButton, PlayerEvent.CloseButton -> leave()
        PlayerEvent.AudioTile -> to(PlayerMode.HandedOffToAudio(mode), PlayerEffect.AutoPipEligible(false), PlayerEffect.HandOffToAudio)
        else -> stay
    }
}

private fun PlayerMode.Active.upright(): PlayerMode.Active = if (this is PlayerMode.Normal) copy(holdPortrait = false) else this

/** The mode that decides the window: the current one, or the one left while the exit animation runs. */
private val PlayerScreenState.window: PlayerMode.Active
    get() = when (val m = mode) {
        is PlayerMode.Active -> m
        is PlayerMode.Leaving -> m.last
    }

/** Fullscreen layout (no info area, black): ⛶, rotated to landscape, or PiP. */
fun fullscreenUi(state: PlayerScreenState, ctx: PlayerContext): Boolean =
    state.inPip || ctx.landscape || state.window is PlayerMode.Fullscreen

/** Requested orientation, via [videoOrientation]. */
fun orientationFor(state: PlayerScreenState, ctx: PlayerContext): Int =
    videoOrientation(state.window is PlayerMode.Fullscreen, ctx.vertical, holdsPortrait(state))

/** ⛶ hides the bars; rotated to landscape without it hides them too (unless portrait is being forced). */
fun barsHidden(state: PlayerScreenState, ctx: PlayerContext): Boolean =
    state.window is PlayerMode.Fullscreen || (ctx.landscape && !holdsPortrait(state))

/** Portrait is forced until the phone is upright (the screen watches the sensor while true). */
fun holdsPortrait(state: PlayerScreenState): Boolean = (state.window as? PlayerMode.Normal)?.holdPortrait == true

/** Leaving the screen pauses, except into the mini player or Now Playing. PlayerController saves the position. */
fun pausesOnDispose(state: PlayerScreenState): Boolean =
    state.mode !is PlayerMode.Minimizing && state.mode !is PlayerMode.HandedOffToAudio

/** Home / app switch auto-enters PiP, via [autoPipEligible]; never for a screen on its way out. */
fun autoPipEligible(state: PlayerScreenState, ctx: PlayerContext): Boolean =
    autoPipEligible(state.mode is PlayerMode.Active, ctx.isPlaying, ctx.audioOnly)

/**
 * Whether a vertical drag in [downward] direction would do something, so the screen claims it: fullscreen → only
 * down (exit); otherwise up (fullscreen) always and down only if it can minimize. Nothing while leaving.
 */
fun swipeClaimable(state: PlayerScreenState, ctx: PlayerContext, downward: Boolean): Boolean = when {
    state.mode !is PlayerMode.Active -> false
    fullscreenUi(state, ctx) -> downward
    else -> !downward || ctx.canMinimize
}
