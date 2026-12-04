package app.unchuko.lock

import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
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
 */
@Composable
fun LockGate(controller: LockController, content: @Composable () -> Unit) {
    val status by controller.status.collectAsStateWithLifecycle()
    var composedOnce by remember { mutableStateOf(false) }
    if (status == LockStatus.Unlocked) composedOnce = true
    val locked = status != LockStatus.Unlocked

    Box(Modifier.fillMaxSize()) {
        if (composedOnce) {
            Box(if (locked) Modifier.fillMaxSize().alpha(0f).clearAndSetSemantics {} else Modifier.fillMaxSize()) {
                content()
            }
        }
        when (status) {
            LockStatus.Loading -> Box(Modifier.fillMaxSize().background(UnchukoTheme.colors.bg).blockTouches())
            LockStatus.Locked -> Box(Modifier.fillMaxSize().blockTouches()) { LockScreen(controller) }
            LockStatus.Unlocked -> Unit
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
