package app.unchuko.settings

import android.content.SharedPreferences
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.unchuko.design.UIcons
import app.unchuko.design.UnchukoTheme
import app.unchuko.design.components.UButton
import app.unchuko.design.components.UButtonStyle
import app.unchuko.design.components.UGroup
import app.unchuko.design.components.UListRow
import app.unchuko.design.components.USeparator
import app.unchuko.engine.MediaEngine
import app.unchuko.engine.UpdateOutcome
import app.unchuko.engine.YtDlpUpdater
import app.unchuko.update.YtDlpCheckRecord
import app.unchuko.update.lastCheckedLabel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject

/**
 * Result + time of the last yt-dlp check (automatic or manual). Persisted in [prefs] when given, so Settings
 * shows "Last checked … · Up to date" in every process, not only the one that ran the check.
 */
class YtDlpStatus(
    private val prefs: SharedPreferences? = null,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val _lastCheck = MutableStateFlow(YtDlpCheckRecord.decode(prefs?.getString(PREF_KEY, null)))
    val lastCheck: StateFlow<YtDlpCheckRecord?> = _lastCheck.asStateFlow()

    /** Ignores a result older than the one already recorded (two checks finishing out of order). */
    @Synchronized
    fun record(outcome: UpdateOutcome, atMs: Long = now()) {
        val current = _lastCheck.value
        if (current != null && atMs < current.atMs) return
        val rec = YtDlpCheckRecord(atMs, outcome)
        prefs?.edit()?.putString(PREF_KEY, rec.encode())?.apply()
        _lastCheck.value = rec
    }

    /** Runs [check] and records its result stamped with the time it started, so a slower, older check loses. */
    suspend fun recordCheck(check: suspend () -> UpdateOutcome): UpdateOutcome {
        val startedAt = now()
        return check().also { record(it, atMs = startedAt) }
    }

    companion object {
        const val PREF_KEY = "ytdlp_last_outcome"
    }
}

/** "Up to date" / "Updated to <v>" / "Update failed: <reason>" (no doubled prefix). */
fun updateOutcomeLabel(outcome: UpdateOutcome): String = when (outcome) {
    UpdateOutcome.UpToDate -> "Up to date"
    is UpdateOutcome.Updated -> "Updated to ${outcome.version}"
    is UpdateOutcome.Failed -> "Update failed: " + outcome.reason.removePrefix("Update failed: ")
}

/** Settings → yt-dlp: current version, channel (Stable only in v1), check for updates. */
@Composable
fun YtDlpScreen(onBack: () -> Unit) {
    val engine = koinInject<MediaEngine>()
    val updater = koinInject<YtDlpUpdater>()
    val status = koinInject<YtDlpStatus>()
    val scope = rememberCoroutineScope()
    var version by remember { mutableStateOf<String?>(null) }
    var checking by remember { mutableStateOf(false) }
    val last by status.lastCheck.collectAsStateWithLifecycle()

    LaunchedEffect(last) { version = withContext(Dispatchers.IO) { engine.ytDlpVersion() } }

    SettingsSubScreen("yt-dlp", onBack) {
        UGroup(footer = "yt-dlp downloads from video sites. Updates come from GitHub and are checked against their SHA-256 sums.") {
            UListRow(title = "Version", icon = UIcons.Retry, tileColor = androidx.compose.ui.graphics.Color(0xFFFF2D55),
                value = version ?: "Bundled")
            USeparator()
            UListRow(title = "Channel", value = "Stable")
        }
        UButton(
            if (checking) "Checking…" else "Check for updates",
            onClick = {
                checking = true
                scope.launch {
                    try {
                        status.recordCheck { updater.updateIfNewer() }
                    } finally {
                        checking = false
                    }
                }
            },
            style = UButtonStyle.Tinted,
            enabled = !checking,
            modifier = Modifier.fillMaxWidth(),
        )
        last?.let {
            Text(
                lastCheckedLabel(it, System.currentTimeMillis()),
                style = UnchukoTheme.type.subhead,
                color = if (it.outcome is UpdateOutcome.Failed) UnchukoTheme.colors.danger else UnchukoTheme.colors.label2,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        }
    }
}
