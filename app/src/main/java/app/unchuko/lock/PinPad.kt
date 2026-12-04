package app.unchuko.lock

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.unchuko.data.security.LockoutPolicy
import app.unchuko.data.security.PinHasher
import app.unchuko.design.Radius
import app.unchuko.design.UIcons
import app.unchuko.design.UnchukoTheme

/**
 * Digits typed so far, kept in a CharArray (not a String) so they can be wiped. [take] hands the caller a
 * copy and wipes the buffer; the caller clears its copy after hashing/verifying.
 */
@Stable
class PinBuffer(private val max: Int = PinHasher.MAX_LENGTH) {
    private val chars = CharArray(max)
    var length by mutableIntStateOf(0)
        private set

    fun add(c: Char): Boolean {
        if (length >= max || c !in '0'..'9') return false
        chars[length] = c
        length++
        return true
    }

    fun delete() {
        if (length > 0) {
            length--
            chars[length] = '\u0000'
        }
    }

    fun take(): CharArray = chars.copyOf(length).also { clear() }

    fun clear() {
        chars.fill('\u0000')
        length = 0
    }
}

/** "Enter your 6-digit PIN" for 6, "Enter your PIN" otherwise (Figma 10 App Lock). */
fun enterPinSubtitle(pinLength: Int): String = if (pinLength == 6) "Enter your 6-digit PIN" else "Enter your PIN"

/** Footnote under the keypad: lockout countdown, or the attempts-left warning once failures ≥ 2. */
fun lockFootnote(failures: Int, remainingMs: Long): String? {
    if (remainingMs > 0) {
        val totalSec = (remainingMs + 999) / 1000
        return "Try again in %d:%02d".format(totalSec / 60, totalSec % 60)
    }
    if (failures < 2) return null
    val (left, delay) = LockoutPolicy.nextLockout(failures)
    val attempts = if (left == 1) "1 attempt" else "$left attempts"
    return "$attempts left before a ${lockoutLabel(delay)} lockout"
}

private fun lockoutLabel(ms: Long): String {
    val sec = ms / 1000
    return if (sec < 60) "$sec-second" else "${sec / 60}-minute"
}

/**
 * Full-screen PIN layout: tile, title, subtitle, dots, 3×4 keypad (bottom-left [leftKey], bottom-right delete),
 * footnote and an optional [bottom] slot (e.g. "Continue" in PIN setup).
 */
@Composable
fun PinEntryLayout(
    title: String,
    subtitle: String,
    dotCount: Int,
    entered: Int,
    footnote: String?,
    enabled: Boolean,
    onDigit: (Char) -> Unit,
    onDelete: () -> Unit,
    leftKey: (@Composable () -> Unit)? = null,
    bottom: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val colors = UnchukoTheme.colors
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bg)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 24.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            Modifier.size(72.dp).clip(RoundedCornerShape(Radius.xl)).background(colors.accentSoft),
            contentAlignment = Alignment.Center,
        ) {
            Icon(UIcons.Lock, contentDescription = null, tint = colors.accent, modifier = Modifier.size(34.dp))
        }
        Spacer(Modifier.height(20.dp))
        Text(title, style = UnchukoTheme.type.title2, color = colors.label, textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        Text(subtitle, style = UnchukoTheme.type.subhead, color = colors.label2, textAlign = TextAlign.Center)
        Spacer(Modifier.height(28.dp))
        PinDots(count = maxOf(dotCount, entered), filled = entered)
        Spacer(Modifier.height(40.dp))
        Keypad(enabled = enabled, onDigit = onDigit, onDelete = onDelete, leftKey = leftKey)
        Spacer(Modifier.height(24.dp))
        Box(Modifier.height(36.dp), contentAlignment = Alignment.TopCenter) {
            if (footnote != null) {
                Text(footnote, style = UnchukoTheme.type.footnote, color = colors.label2, textAlign = TextAlign.Center)
            }
        }
        if (bottom != null) bottom()
    }
}

@Composable
private fun PinDots(count: Int, filled: Int) {
    val colors = UnchukoTheme.colors
    Row(
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.semantics { contentDescription = "$filled of $count digits entered" },
    ) {
        repeat(count) { i ->
            val m = Modifier.size(13.dp).clip(CircleShape)
            Box(if (i < filled) m.background(colors.label) else m.border(1.5.dp, colors.label3, CircleShape))
        }
    }
}

@Composable
private fun Keypad(
    enabled: Boolean,
    onDigit: (Char) -> Unit,
    onDelete: () -> Unit,
    leftKey: (@Composable () -> Unit)?,
) {
    val rows = listOf("123", "456", "789")
    Column(verticalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.alpha(if (enabled) 1f else 0.4f)) {
        rows.forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                row.forEach { d -> DigitKey(d, enabled) { onDigit(d) } }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            Box(Modifier.size(76.dp), contentAlignment = Alignment.Center) { leftKey?.invoke() }
            DigitKey('0', enabled) { onDigit('0') }
            IconKey(UIcons.Close, "Delete", enabled, onDelete)
        }
    }
}

@Composable
private fun DigitKey(digit: Char, enabled: Boolean, onClick: () -> Unit) {
    val colors = UnchukoTheme.colors
    Box(
        Modifier.size(76.dp).clip(CircleShape).background(colors.surface).clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(digit.toString(), style = UnchukoTheme.type.title1, color = colors.label)
    }
}

/** Transparent 76dp key with an icon (delete, fingerprint). */
@Composable
fun IconKey(icon: ImageVector, description: String, enabled: Boolean = true, onClick: () -> Unit) {
    val colors = UnchukoTheme.colors
    Box(
        Modifier.size(76.dp).clip(CircleShape).clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = description, tint = if (icon == UIcons.Close) colors.label else colors.accent,
            modifier = Modifier.size(28.dp))
    }
}
