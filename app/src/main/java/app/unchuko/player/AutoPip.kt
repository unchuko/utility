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
 */
class AutoPip {
    private val _eligible = MutableStateFlow(false)
    val eligible: StateFlow<Boolean> = _eligible.asStateFlow()

    @Volatile
    var aspect: Rational = Rational(16, 9)

    /** Both values together, so the API 31+ params also refresh when only the aspect changes while playing. */
    private val _params = MutableStateFlow(false to aspect)
    val params: StateFlow<Pair<Boolean, Rational>> = _params.asStateFlow()

    fun update(eligible: Boolean, aspect: Rational) {
        // Aspect first: a collector woken by the eligibility change must see the matching aspect.
        this.aspect = aspect
        _eligible.value = eligible
        _params.value = eligible to aspect
    }
}
