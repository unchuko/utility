package app.unchuko.player

/** Where playback starts given a saved resume position. */
object ResumePolicy {
    private const val MIN_RESUME_MS = 5_000L
    private const val NEAR_END_FRACTION = 0.95

    /** 0 if [resumeMs] is under 5 s or past 95 % of [durationMs] (unknown duration ≤ 0 skips that check). */
    fun startPositionMs(resumeMs: Long, durationMs: Long): Long = when {
        resumeMs < MIN_RESUME_MS -> 0
        durationMs > 0 && resumeMs > NEAR_END_FRACTION * durationMs -> 0
        else -> resumeMs
    }
}
