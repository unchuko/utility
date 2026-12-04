package app.unchuko.settings

import androidx.activity.compose.BackHandler
import app.unchuko.nav.Player
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.unchuko.data.entities.LibraryItem
import app.unchuko.data.security.PinHasher
import app.unchuko.data.settings.LockSettings
import app.unchuko.design.UIcons
import app.unchuko.design.UnchukoTheme
import app.unchuko.design.components.UButton
import app.unchuko.design.components.UButtonStyle
import app.unchuko.design.components.UGroup
import app.unchuko.design.components.USeparator
import app.unchuko.lock.IconKey
import app.unchuko.lock.LockController
import app.unchuko.lock.PinBuffer
import app.unchuko.lock.PinEntryLayout
import app.unchuko.lock.PinResult
import app.unchuko.lock.enterPinSubtitle
import app.unchuko.lock.findFragmentActivity
import app.unchuko.lock.lockFootnote
import app.unchuko.lock.promptBiometric
import app.unchuko.lock.strongBiometricAvailable
import app.unchuko.ui.LocalSnackbar
import app.unchuko.ui.cardMeta
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject

/** Settings → Hidden items: lock must be on, then a PIN / fingerprint confirmation on every visit. */
@Composable
fun HiddenItemsScreen(
    onBack: () -> Unit,
    onPrivacySecurity: () -> Unit,
    onPlay: (Player) -> Unit = {},
    vm: HiddenItemsViewModel = koinViewModel(),
) {
    val access by vm.access.collectAsStateWithLifecycle()
    val snackbar = LocalSnackbar.current
    LaunchedEffect(vm) { vm.messages.collect { snackbar.showSnackbar(it) } }

    when (val a = access) {
        HiddenAccess.Loading -> SettingsSubScreen("Hidden items", onBack) {}
        HiddenAccess.NeedsUnlock -> UnlockPrompt(title = "Hidden items", onUnlocked = vm::onUnlocked, onCancel = onBack)
        HiddenAccess.LockOff -> SettingsSubScreen("Hidden items", onBack) {
            Text(
                "Turn on App lock to view hidden items",
                style = UnchukoTheme.type.subhead,
                color = UnchukoTheme.colors.label2,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            UButton("Privacy & Security", onClick = onPrivacySecurity, style = UButtonStyle.Tinted,
                modifier = Modifier.fillMaxWidth())
        }
        is HiddenAccess.Unlocked -> SettingsSubScreen("Hidden items", onBack) {
            if (a.items.isEmpty()) {
                Text("No hidden items", style = UnchukoTheme.type.subhead, color = UnchukoTheme.colors.label2,
                    modifier = Modifier.padding(horizontal = 16.dp))
            } else {
                UGroup(footer = "Hidden files live in Unchuko's private storage. Unhide moves them back to your library.") {
                    a.items.forEachIndexed { i, item ->
                        if (i > 0) USeparator()
                        HiddenRow(item, onPlay = { onPlay(hiddenPlayRoute(item)) }) { vm.unhide(item) }
                    }
                }
            }
        }
    }
}

@Composable
private fun HiddenRow(item: LibraryItem, onPlay: () -> Unit, onUnhide: () -> Unit) {
    val colors = UnchukoTheme.colors
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(item.title, style = UnchukoTheme.type.body, color = colors.label, maxLines = 2)
            Text(item.cardMeta(), style = UnchukoTheme.type.footnote, color = colors.label2, maxLines = 1)
        }
        Text(
            "Play",
            style = UnchukoTheme.type.body,
            color = colors.accent,
            modifier = Modifier.clickable(onClick = onPlay).padding(vertical = 6.dp),
        )
        Text(
            "Unhide",
            style = UnchukoTheme.type.body,
            color = colors.accent,
            modifier = Modifier.clickable(onClick = onUnhide).padding(vertical = 6.dp),
        )
    }
}

/**
 * Play from Hidden items (only reachable once unlocked): the one route allowed to open a hidden item.
 * Videos open the player; audio goes on to PlayerController / Now Playing (generic metadata, R26).
 */
internal fun hiddenPlayRoute(item: LibraryItem): Player = Player(item.id, fromHidden = true)

/** PIN (or fingerprint) confirmation; shares failure counting / lockout with the lock screen. */
@Composable
fun UnlockPrompt(title: String, onUnlocked: () -> Unit, onCancel: () -> Unit) {
    val controller = koinInject<LockController>()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val lockState by controller.lockSettings.collectAsStateWithLifecycle()
    val lock = lockState ?: LockSettings()
    val buffer = remember { PinBuffer() }
    var busy by remember { mutableStateOf(false) }
    var remaining by remember { mutableLongStateOf(0L) }
    val biometricAvailable = remember(context) { strongBiometricAvailable(context) }
    val activity = remember(context) { context.findFragmentActivity() }

    BackHandler {
        buffer.clear()
        onCancel()
    }
    LaunchedEffect(lock.state) {
        remaining = controller.policy.remainingMs(lock.state)
        while (remaining > 0) {
            delay((remaining - 1) % 1_000 + 1)
            remaining = controller.policy.remainingMs(lock.state)
        }
    }
    val pinLength = lock.pinLength.takeIf { it in PinHasher.MIN_LENGTH..PinHasher.MAX_LENGTH }
    fun submit() {
        if (busy) return
        busy = true
        val pin = buffer.take()
        scope.launch {
            if (controller.verify(pin) == PinResult.Success) onUnlocked() else busy = false
        }
    }
    val biometric = lock.useBiometric && biometricAvailable && activity != null
    LaunchedEffect(biometric) {
        if (biometric && activity != null) promptBiometric(activity, title, onUnlocked)
    }
    PinEntryLayout(
        title = title,
        subtitle = enterPinSubtitle(pinLength ?: 0),
        dotCount = pinLength ?: PinHasher.MIN_LENGTH,
        entered = buffer.length,
        footnote = lockFootnote(lock.state.failures, remaining),
        enabled = !busy && remaining <= 0,
        onDigit = { d -> if (buffer.add(d) && pinLength != null && buffer.length == pinLength) submit() },
        onDelete = buffer::delete,
        leftKey = if (biometric && activity != null) {
            { IconKey(UIcons.Fingerprint, "Confirm with fingerprint") { promptBiometric(activity, title, onUnlocked) } }
        } else null,
        bottom = if (pinLength == null && buffer.length >= PinHasher.MIN_LENGTH) {
            { UButton("Continue", onClick = ::submit, style = UButtonStyle.Plain) }
        } else null,
    )
}
