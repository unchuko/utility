package app.unchuko.player

import android.util.Rational
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Home / app-switch enters PiP only while a video (not audio-only) is playing on the video screen. */
fun autoPipEligible(onVideoScreen: Boolean, isPlaying: Boolean, audioOnly: Boolean): Boolean =
    onVideoScreen && isPlaying && !audioOnly

/**
 * Bridge between the video screen (which knows what is playing) and [app.unchuko.MainActivity] (which owns the
 * PiP params / `onUserLeaveHint`). The screen [update]s it; the activity reads [eligible] and [aspect].
 * Two video screens can be composed at once (one fading out while the next comes in): each [claim]s with its own
 * token, and only the latest owner's updates and [release] count, so the old one can't reset the new one's state.
 */
class AutoPip {
    private val _eligible = MutableStateFlow(false)
    val eligible: StateFlow<Boolean> = _eligible.asStateFlow()

    @Volatile
    var aspect: Rational = Rational(16, 9)

    /** Both values together, so the API 31+ params also refresh when only the aspect changes while playing. */
    private val _params = MutableStateFlow(false to aspect)
    val params: StateFlow<Pair<Boolean, Rational>> = _params.asStateFlow()

    @Volatile
    private var owner: Any? = null

    /** A video screen took over (the newest composed screen wins). */
    fun claim(token: Any) {
        owner = token
    }

    /** True if [token] is the current owner (the screen disposing it may then reset shared screen state). */
    fun isOwner(token: Any): Boolean = owner === token

    /** The owning screen went away: auto-PiP off. Returns false (and changes nothing) for a stale owner. */
    fun release(token: Any): Boolean {
        if (owner !== token) return false
        owner = null
        update(false, aspect)
        return true
    }

    /** [token] null: unconditional; otherwise ignored unless [token] is the current owner. */
    fun update(eligible: Boolean, aspect: Rational, token: Any? = null) {
        if (token != null && owner !== token) return
        // Aspect first: a collector woken by the eligibility change must see the matching aspect.
        this.aspect = aspect
        _eligible.value = eligible
        _params.value = eligible to aspect
    }
}
