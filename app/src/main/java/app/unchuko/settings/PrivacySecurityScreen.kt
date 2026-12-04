package app.unchuko.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.unchuko.data.security.PinHasher
import app.unchuko.data.settings.LockSettings
import app.unchuko.data.settings.SettingsStore
import app.unchuko.design.UIcons
import app.unchuko.design.UnchukoTheme
import app.unchuko.design.components.UButton
import app.unchuko.design.components.UButtonStyle
import app.unchuko.design.components.UGroup
import app.unchuko.design.components.UListRow
import app.unchuko.design.components.USeparator
import app.unchuko.design.components.USheet
import app.unchuko.design.components.UToggle
import app.unchuko.lock.IconKey
import app.unchuko.lock.LockController
import app.unchuko.lock.PinBuffer
import app.unchuko.lock.PinEntryLayout
import app.unchuko.lock.PinResult
import app.unchuko.lock.enterPinSubtitle
import app.unchuko.lock.findFragmentActivity
import app.unchuko.lock.isActive
import app.unchuko.lock.lockFootnote
import app.unchuko.lock.promptBiometric
import app.unchuko.lock.strongBiometricAvailable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

/** Auto-lock choices (seconds in the background before relocking). */
val AUTO_LOCK_OPTIONS = listOf(0 to "Immediately", 60 to "1 minute", 300 to "5 minutes", 900 to "15 minutes")

private fun autoLockLabel(sec: Int) = AUTO_LOCK_OPTIONS.firstOrNull { it.first == sec }?.second ?: "$sec seconds"

private sealed interface PinFlow {
    data class Set(val footnote: String? = null) : PinFlow
    class Confirm(val first: CharArray) : PinFlow
    data object Disable : PinFlow
}

/** Ruling R27: App lock, fingerprint, auto-lock, signed-in sites, cookie import. */
@Composable
fun PrivacySecurityScreen(onBack: () -> Unit, onSignedInSites: () -> Unit, onImportCookies: () -> Unit) {
    val store = koinInject<SettingsStore>()
    val controller = koinInject<LockController>()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val lockState by controller.lockSettings.collectAsStateWithLifecycle()
    val lock = lockState ?: LockSettings()
    val biometricAvailable = remember(context) { strongBiometricAvailable(context) }
    var flow by remember { mutableStateOf<PinFlow?>(null) }
    var autoLockPicker by remember { mutableStateOf(false) }

    val current = flow
    if (current != null) {
        PinFlowScreen(current, lock, controller, biometricAvailable, onFlow = { flow = it })
        return
    }

    SettingsSubScreen("Privacy & Security", onBack) {
        UGroup(footer = "Ask for a PIN when you open Unchuko. Screenshots are blocked while the lock is on.") {
            UListRow(
                title = "App lock",
                icon = UIcons.Lock,
                trailing = {
                    UToggle(checked = lock.isActive, onCheckedChange = { on ->
                        flow = if (on) PinFlow.Set() else PinFlow.Disable
                    })
                },
            )
            if (biometricAvailable) {
                USeparator()
                UListRow(
                    title = "Use fingerprint",
                    icon = UIcons.Fingerprint,
                    trailing = {
                        UToggle(checked = lock.useBiometric, onCheckedChange = { on ->
                            scope.launch { store.updateLock { it.copy(useBiometric = on) } }
                        })
                    },
                )
            }
            USeparator()
            UListRow(
                title = "Auto-lock",
                icon = UIcons.Shield,
                value = autoLockLabel(lock.autoLockAfterSec),
                onClick = { autoLockPicker = true },
            )
        }
        UGroup {
            UListRow(title = "Signed-in sites", icon = UIcons.Globe, onClick = onSignedInSites)
            USeparator()
            UListRow(title = "Import cookies file", icon = UIcons.Download, onClick = onImportCookies)
        }
    }

    if (autoLockPicker) {
        USheet(onDismiss = { autoLockPicker = false }) {
            UGroup(label = "Auto-lock", modifier = Modifier.padding(16.dp)) {
                AUTO_LOCK_OPTIONS.forEachIndexed { i, (sec, label) ->
                    if (i > 0) USeparator()
                    UListRow(
                        title = label,
                        trailing = {
                            if (lock.autoLockAfterSec == sec) {
                                Icon(UIcons.Check, contentDescription = "Selected", tint = UnchukoTheme.colors.accent,
                                    modifier = Modifier.size(18.dp))
                            }
                        },
                        onClick = {
                            autoLockPicker = false
                            scope.launch { store.updateLock { it.copy(autoLockAfterSec = sec) } }
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun PinFlowScreen(
    flow: PinFlow,
    lock: LockSettings,
    controller: LockController,
    biometricAvailable: Boolean,
    onFlow: (PinFlow?) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val buffer = remember(flow) { PinBuffer() }
    var busy by remember(flow) { mutableStateOf(false) }
    var remaining by remember { mutableLongStateOf(0L) }

    fun cancel() {
        buffer.clear()
        (flow as? PinFlow.Confirm)?.first?.fill('\u0000')
        onFlow(null)
    }
    BackHandler { cancel() }

    when (flow) {
        is PinFlow.Set -> PinEntryLayout(
            title = "Set a PIN",
            subtitle = "Enter ${PinHasher.MIN_LENGTH} to ${PinHasher.MAX_LENGTH} digits",
            dotCount = PinHasher.MIN_LENGTH,
            entered = buffer.length,
            footnote = flow.footnote,
            enabled = true,
            onDigit = { buffer.add(it) },
            onDelete = buffer::delete,
            bottom = {
                UButton(
                    "Continue",
                    onClick = { onFlow(PinFlow.Confirm(buffer.take())) },
                    style = UButtonStyle.Primary,
                    enabled = buffer.length >= PinHasher.MIN_LENGTH,
                )
            },
        )

        is PinFlow.Confirm -> {
            fun check() {
                if (busy) return
                val second = buffer.take()
                if (!second.contentEquals(flow.first)) {
                    second.fill('\u0000')
                    flow.first.fill('\u0000')
                    onFlow(PinFlow.Set(footnote = "PINs don't match"))
                    return
                }
                second.fill('\u0000')
                busy = true
                scope.launch {
                    controller.enable(flow.first) // hashes off Main, wipes the array
                    onFlow(null)
                }
            }
            PinEntryLayout(
                title = "Confirm your PIN",
                subtitle = "Enter it again",
                dotCount = flow.first.size,
                entered = buffer.length,
                footnote = null,
                enabled = !busy,
                onDigit = { d -> if (buffer.add(d) && buffer.length == flow.first.size) check() },
                onDelete = buffer::delete,
            )
        }

        PinFlow.Disable -> {
            // Remaining lockout from earlier failures (shared with the lock screen) ticks down here too.
            LaunchedEffect(lock.state) {
                remaining = controller.policy.remainingMs(lock.state)
                while (remaining > 0) {
                    delay((remaining - 1) % 1_000 + 1)
                    remaining = controller.policy.remainingMs(lock.state)
                }
            }
            val activity = remember(context) { context.findFragmentActivity() }
            val biometric = lock.useBiometric && biometricAvailable && activity != null
            val turnOff: () -> Unit = {
                scope.launch {
                    controller.disable()
                    onFlow(null)
                }
            }
            val pinLength = lock.pinLength.takeIf { it in PinHasher.MIN_LENGTH..PinHasher.MAX_LENGTH }
            fun submit() {
                if (busy) return
                busy = true
                val pin = buffer.take()
                scope.launch {
                    if (controller.verify(pin) == PinResult.Success) turnOff() else busy = false
                }
            }
            PinEntryLayout(
                title = "Turn off app lock",
                subtitle = enterPinSubtitle(pinLength ?: 0),
                dotCount = pinLength ?: PinHasher.MIN_LENGTH,
                entered = buffer.length,
                footnote = lockFootnote(lock.state.failures, remaining),
                enabled = !busy && remaining <= 0,
                onDigit = { d -> if (buffer.add(d) && pinLength != null && buffer.length == pinLength) submit() },
                onDelete = buffer::delete,
                leftKey = if (biometric) {
                    { IconKey(UIcons.Fingerprint, "Confirm with fingerprint") {
                        promptBiometric(activity, "Turn off app lock", turnOff)
                    } }
                } else null,
                bottom = if (pinLength == null && buffer.length >= PinHasher.MIN_LENGTH) {
                    { UButton("Continue", onClick = ::submit, style = UButtonStyle.Plain) }
                } else null,
            )
        }
    }
}
