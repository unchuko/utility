package app.unchuko.lock

import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import app.unchuko.design.motion.UMotion
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import app.unchuko.data.settings.LockSettings
import app.unchuko.design.UnchukoTheme
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Wraps the main activity's content behind the app lock.
 * - Until the first unlock in this activity, [content] is not composed at all (nothing to leak).
 * - On a relock, [content] stays composed (navigation state survives) but is invisible, removed from
 *   accessibility and covered by the lock screen, which also swallows every touch.
 * - Locking is instant (same frame). Only Locked → Unlocked fades the lock screen out
 *   ([UMotion.ShortMillis]), over content that is already allowed to show; with "Remove animations" it's instant.
 */
@Composable
fun LockGate(controller: LockController, content: @Composable () -> Unit) {
    val status by controller.status.collectAsStateWithLifecycle()
    LockGate(status, lockScreen = { LockScreen(controller) }, content = content)
}

/** Test tag of the lock screen layer (shown while locked and during the unlock fade). */
internal const val LOCK_OVERLAY_TAG = "lock_overlay"

@Composable
internal fun LockGate(status: LockStatus, lockScreen: @Composable () -> Unit, content: @Composable () -> Unit) {
    var composedOnce by remember { mutableStateOf(false) }
    if (status == LockStatus.Unlocked) composedOnce = true
    val locked = status != LockStatus.Unlocked

    // Unlock fade: only from Locked (not the cold-start Loading); any status change ends a running fade.
    val reduced = UnchukoTheme.reducedMotion
    var fading by remember { mutableStateOf(false) }
    var lastStatus by remember { mutableStateOf(status) }
    if (lastStatus != status) {
        fading = lastStatus == LockStatus.Locked && status == LockStatus.Unlocked && !reduced
        lastStatus = status
    }
    val fade = remember { Animatable(1f) }
    LaunchedEffect(fading) {
        if (fading) {
            fade.snapTo(1f)
            fade.animateTo(0f, UMotion.exitTween(UMotion.ShortMillis))
            fading = false
        }
    }

    Box(Modifier.fillMaxSize()) {
        if (composedOnce) {
            Box(if (locked) Modifier.fillMaxSize().alpha(0f).clearAndSetSemantics {} else Modifier.fillMaxSize()) {
                content()
            }
        }
        if (status == LockStatus.Loading) {
            Box(Modifier.fillMaxSize().background(UnchukoTheme.colors.bg).blockTouches())
        } else if (status == LockStatus.Locked || fading) {
            // One slot for locked and fading, so the lock screen isn't recreated (no second biometric prompt).
            Box(
                Modifier
                    .fillMaxSize()
                    .testTag(LOCK_OVERLAY_TAG)
                    // Locked always draws fully opaque on its first frame; only the unlock fade reads the animation.
                    .graphicsLayer { alpha = if (status == LockStatus.Locked) 1f else fade.value }
                    .blockTouches()
            ) {
                // While fading out it is no longer the lock: hidden from accessibility.
                Box(if (locked) Modifier.fillMaxSize() else Modifier.fillMaxSize().clearAndSetSemantics {}) { lockScreen() }
            }
        }
    }
}

private fun Modifier.blockTouches(): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) awaitPointerEvent().changes.forEach { it.consume() }
    }
}

/**
 * FLAG_SECURE (no screenshots, recordings or Recents thumbnail) while the app lock is enabled, applied
 * reactively. Set up front and cleared once the setting is known to be off, so the first frame is covered.
 */
fun ComponentActivity.secureWindowWhileLockEnabled(lock: Flow<LockSettings>) {
    window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
    lifecycleScope.launch {
        lock.map { it.enabled }.distinctUntilChanged().collect { enabled ->
            if (enabled) {
                window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            } else {
                window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
        }
    }
}
