package app.unchuko.lock

import android.os.SystemClock
import app.unchuko.data.security.LockoutPolicy
import app.unchuko.data.security.PinHasher
import app.unchuko.data.settings.LockSettings
import app.unchuko.data.settings.SettingsStore
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** The lock is in force only with a PIN on record (a missing hash cannot be unlocked, so it counts as off). */
val LockSettings.isActive: Boolean get() = enabled && pinHash != null

enum class LockStatus { Loading, Locked, Unlocked }

sealed interface PinResult {
    data object Success : PinResult
    data object Wrong : PinResult
    data object LockedOut : PinResult
}

/**
 * Process-wide app-lock state (Koin single, shared by every activity).
 * - Cold start (process start): locked if the lock is on.
 * - Relocks when the app returns after ≥ autoLockAfterSec in the background (0 = immediately).
 * - Failures and lockout end time are persisted through [SettingsStore] so restarts don't reset them.
 * PBKDF2 runs on [compute] (Default), never on Main.
 */
class LockController(
    private val settings: SettingsStore,
    private val scope: CoroutineScope,
    private val wallClock: () -> Long = System::currentTimeMillis,
    private val elapsed: () -> Long = SystemClock::elapsedRealtime,
    private val compute: CoroutineDispatcher = Dispatchers.Default,
) {
    val policy = LockoutPolicy(elapsed = elapsed, now = wallClock)
    private val _status = MutableStateFlow(LockStatus.Loading)
    val status: StateFlow<LockStatus> = _status.asStateFlow()
    val lockSettings: StateFlow<LockSettings?> = settings.lock.stateIn(scope, SharingStarted.Eagerly, null)

    private val verifyMutex = Mutex()
    private var backgroundAt: Long? = null
    private var externalRequestedAt: Long? = null
    private var externalGrace = false

    init {
        scope.launch {
            val first = settings.lock.first()
            if (_status.value == LockStatus.Loading) {
                _status.value = if (first.isActive) LockStatus.Locked else LockStatus.Unlocked
            }
            // Turning the lock off (or a missing hash) never leaves the user stuck behind the gate.
            settings.lock.collect { if (!it.isActive) _status.value = LockStatus.Unlocked }
        }
    }

    /**
     * Main activity went to the background (onStop, not a configuration change, or entering PiP). A second call
     * before [onForeground] (PiP closed after entering it) keeps the first time, so time spent in PiP counts.
     */
    fun onBackground() {
        val now = elapsed()
        if (backgroundAt == null) backgroundAt = now
        // The grace only counts if we go to the background right after asking for it.
        externalGrace = externalRequestedAt?.let { now - it in 0..EXTERNAL_REQUEST_WINDOW_MS } ?: false
        externalRequestedAt = null
    }

    /** Main activity is visible again (onStart): relock if it was away long enough. */
    fun onForeground() {
        val at = backgroundAt ?: return
        backgroundAt = null
        val grace = externalGrace
        externalGrace = false
        val s = lockSettings.value ?: return
        if (!s.isActive || _status.value != LockStatus.Unlocked) return
        var thresholdMs = s.autoLockAfterSec.coerceAtLeast(0) * 1000L
        // A system picker we launched ourselves (cookie file) gets a short grace even with "Immediately".
        if (grace) thresholdMs = maxOf(thresholdMs, EXTERNAL_GRACE_MS)
        if (elapsed() - at >= thresholdMs) _status.value = LockStatus.Locked
    }

    /**
     * Call right before launching a system UI the app needs (document picker). Honoured only if the app goes to
     * the background within [EXTERNAL_REQUEST_WINDOW_MS], and only for that one trip.
     */
    fun expectExternalActivity() {
        externalRequestedAt = elapsed()
    }

    /** The external UI returned (or failed to launch): drop any pending grace. */
    fun clearExternalActivity() {
        externalRequestedAt = null
    }

    fun remainingLockoutMs(): Long = lockSettings.value?.let { policy.remainingMs(it.state) } ?: 0

    /** Checks [pin] against the stored hash, counting failures; clears [pin] afterwards. Unlocks on success. */
    suspend fun submitPin(pin: CharArray): PinResult {
        val result = verify(pin)
        if (result == PinResult.Success) _status.value = LockStatus.Unlocked
        return result
    }

    /** Same check as [submitPin] without changing the lock status (e.g. confirming before turning the lock off). */
    suspend fun verify(pin: CharArray): PinResult = verifyMutex.withLock {
        try {
            val s = settings.lock.first()
            val stored = s.pinHash ?: return PinResult.Wrong
            if (policy.remainingMs(s.state) > 0) return PinResult.LockedOut
            val ok = withContext(compute) { PinHasher.verify(pin, stored) }
            if (ok) {
                settings.updateLock { it.copy(state = policy.onSuccess()) }
                PinResult.Success
            } else {
                settings.updateLock { it.copy(state = policy.onFailure(it.state)) }
                PinResult.Wrong
            }
        } finally {
            pin.fill('\u0000')
        }
    }

    /** BiometricPrompt (BIOMETRIC_STRONG / device credential) succeeded. */
    fun onBiometricSuccess() {
        _status.value = LockStatus.Unlocked
        scope.launch { settings.updateLock { it.copy(state = policy.onSuccess()) } }
    }

    /** Turns the lock on with a new PIN (hashed off Main); the user is present, so stays unlocked. */
    suspend fun enable(pin: CharArray) {
        try {
            val length = pin.size
            val hash = withContext(compute) { PinHasher.hash(pin) }
            settings.updateLock {
                it.copy(enabled = true, pinHash = hash, pinLength = length, state = policy.onSuccess())
            }
            _status.value = LockStatus.Unlocked
        } finally {
            pin.fill('\u0000')
        }
    }

    /** Turns the lock off. Callers must have verified the PIN or biometric first. */
    suspend fun disable() {
        settings.updateLock { it.copy(enabled = false, pinHash = null, pinLength = 0, state = policy.onSuccess()) }
    }

    companion object {
        const val EXTERNAL_GRACE_MS = 5 * 60_000L
        const val EXTERNAL_REQUEST_WINDOW_MS = 10_000L
    }
}

/** An external (deep-link) route is only acted on once the app is unlocked; until then it stays pending. */
fun routeWhenUnlocked(route: Any?, status: LockStatus): Any? = route.takeIf { status == LockStatus.Unlocked }

enum class PipLockEvent { Background, Foreground }

/**
 * Picture-in-picture pauses the activity without stopping it, so onStop/onStart never fire. Entering PiP counts as
 * going to the background; returning to full screen while still started counts as coming back (relock check).
 * Leaving PiP while stopped (the PiP window was closed) needs nothing: onStop already covers it.
 */
fun pipLockEvent(inPip: Boolean, started: Boolean): PipLockEvent? = when {
    inPip -> PipLockEvent.Background
    started -> PipLockEvent.Foreground
    else -> null
}
