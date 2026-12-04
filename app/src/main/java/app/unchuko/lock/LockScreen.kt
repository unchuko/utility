package app.unchuko.lock

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.unchuko.data.security.PinHasher
import app.unchuko.design.UIcons
import app.unchuko.design.components.UButton
import app.unchuko.design.components.UButtonStyle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Figma "10 App Lock". Auto-submits once the stored PIN length is typed; offers biometric if enabled. */
@Composable
fun LockScreen(controller: LockController) {
    val context = LocalContext.current
    val settings by controller.lockSettings.collectAsStateWithLifecycle()
    val activity = remember(context) { context.findFragmentActivity() }
    val biometricAvailable = remember(context) { strongBiometricAvailable(context) }
    val s = settings ?: return
    val scope = rememberCoroutineScope()
    val buffer = remember { PinBuffer() }
    var verifying by remember { mutableStateOf(false) }
    var remaining by remember { mutableLongStateOf(controller.policy.remainingMs(s.state)) }

    // Tick the lockout countdown (state is persisted, so this also resumes a lockout after a restart).
    LaunchedEffect(s.state) {
        remaining = controller.policy.remainingMs(s.state)
        while (remaining > 0) {
            delay((remaining - 1) % 1_000 + 1) // wake at the next whole-second boundary
            remaining = controller.policy.remainingMs(s.state)
        }
    }

    val biometric = s.useBiometric && activity != null && biometricAvailable
    val showBiometric = {
        if (activity != null) promptBiometric(activity, "Unlock Unchuko", controller::onBiometricSuccess)
    }
    // Offer biometric once when the lock screen appears.
    LaunchedEffect(Unit) { if (biometric) showBiometric() }

    // Back while locked leaves the app instead of revealing (or navigating) what's behind.
    BackHandler { activity?.moveTaskToBack(true) }

    val locked = remaining > 0
    val pinLength = s.pinLength.takeIf { it in PinHasher.MIN_LENGTH..PinHasher.MAX_LENGTH }
    fun submit() {
        if (verifying) return
        verifying = true
        val pin = buffer.take()
        scope.launch {
            controller.submitPin(pin) // clears pin
            verifying = false
        }
    }

    PinEntryLayout(
        title = "Unchuko is locked",
        subtitle = enterPinSubtitle(pinLength ?: 0),
        dotCount = pinLength ?: PinHasher.MIN_LENGTH,
        entered = buffer.length,
        footnote = lockFootnote(s.state.failures, remaining),
        enabled = !locked && !verifying,
        onDigit = { d ->
            if (buffer.add(d) && pinLength != null && buffer.length == pinLength) submit()
        },
        onDelete = buffer::delete,
        leftKey = if (biometric) {
            { IconKey(UIcons.Fingerprint, "Unlock with fingerprint", onClick = showBiometric) }
        } else null,
        // Only for a PIN stored without its length (shouldn't happen): no way to auto-submit.
        bottom = if (pinLength == null && buffer.length >= PinHasher.MIN_LENGTH) {
            { UButton("Unlock", onClick = ::submit, style = UButtonStyle.Plain, enabled = !locked && !verifying) }
        } else null,
    )
}
