package app.unchuko.data.security

import app.unchuko.data.settings.LockState

/**
 * Failed-PIN lockout. Delay by failure count: 1–4 → none, 5 → 30 s, 6 → 60 s, 7 → 5 min, ≥ 8 → 15 min.
 *
 * [now] is wall-clock ms (System.currentTimeMillis) so a persisted [LockState.lockedUntilMs] survives reboots.
 * [remainingMs] is capped at the delay for the current failure count, so moving the clock backwards cannot
 * extend a lockout indefinitely.
 */
class LockoutPolicy(
    /**
     * Uptime ms (SystemClock.elapsedRealtime). When given, a same-boot deadline is stored too and the lockout
     * holds while EITHER deadline is ahead, so moving the wall clock forward doesn't clear it before a reboot.
     */
    private val elapsed: (() -> Long)? = null,
    private val now: () -> Long,
) {
    fun onFailure(s: LockState): LockState {
        val failures = (s.failures + 1).coerceAtMost(MAX_COUNTED)
        val delay = delayFor(failures)
        return LockState(
            failures = failures,
            lockedUntilMs = if (delay > 0) now() + delay else 0,
            elapsedUntilMs = if (delay > 0 && elapsed != null) elapsed.invoke() + delay else 0,
        )
    }

    fun onSuccess(): LockState = LockState()

    fun remainingMs(s: LockState): Long {
        val cap = delayFor(s.failures).coerceAtLeast(0)
        val wall = if (s.lockedUntilMs <= 0) 0 else (s.lockedUntilMs - now()).coerceIn(0, cap)
        return maxOf(wall, sameBootRemainingMs(s, cap))
    }

    /** Uptime restarts at boot: if it is below the uptime the lockout began at, this is a new boot (ignore). */
    private fun sameBootRemainingMs(s: LockState, cap: Long): Long {
        val clock = elapsed ?: return 0
        if (s.elapsedUntilMs <= 0) return 0
        val uptime = clock()
        if (uptime < s.elapsedUntilMs - cap) return 0
        return (s.elapsedUntilMs - uptime).coerceIn(0, cap)
    }

    companion object {
        private const val MAX_COUNTED = 1_000

        fun delayFor(failures: Int): Long = when {
            failures < 5 -> 0
            failures == 5 -> 30_000
            failures == 6 -> 60_000
            failures == 7 -> 300_000
            else -> 900_000
        }

        /** Failures until the next one that triggers a lockout, and that lockout's length (for the UI hint). */
        fun nextLockout(failures: Int): Pair<Int, Long> {
            var k = failures + 1
            while (delayFor(k) == 0L) k++
            return (k - failures) to delayFor(k)
        }
    }
}
