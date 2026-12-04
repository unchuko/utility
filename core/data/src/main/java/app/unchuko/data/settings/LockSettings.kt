package app.unchuko.data.settings

data class LockState(
    val failures: Int = 0,
    val lockedUntilMs: Long = 0,
    /** Same-boot lockout end in elapsedRealtime ms (0 = none); see LockoutPolicy. */
    val elapsedUntilMs: Long = 0,
)

data class LockSettings(
    val enabled: Boolean = false,
    val pinHash: String? = null,
    val useBiometric: Boolean = true,
    val autoLockAfterSec: Int = 60,
    val state: LockState = LockState(),
    /** Digits in the PIN (6–12) so the lock screen can auto-submit; 0 = unknown. */
    val pinLength: Int = 0
)
