package app.unchuko.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.unchuko.data.dao.PresetDao
import app.unchuko.data.entities.SitePreset
import app.unchuko.data.settings.DownloadSettings
import app.unchuko.data.settings.SettingsStore
import app.unchuko.design.UIcons
import app.unchuko.design.UnchukoTheme
import app.unchuko.design.components.UGroup
import app.unchuko.design.components.UListRow
import app.unchuko.design.components.USeparator
import app.unchuko.design.components.USheet
import app.unchuko.design.components.UToggle
import app.unchuko.engine.siteDisplayName
import app.unchuko.sheet.PresetResolver
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

/** Default subtitle language choices (code → label); null = Off. */
val SUBTITLE_LANGUAGES: List<Pair<String?, String>> = listOf(
    null to "Off",
    "en" to "English",
    "es" to "Spanish",
    "fr" to "French",
    "de" to "German",
    "pt" to "Portuguese",
    "it" to "Italian",
    "hi" to "Hindi",
    "bn" to "Bengali",
    "ar" to "Arabic",
    "ja" to "Japanese",
    "ko" to "Korean",
    "zh" to "Chinese",
)

fun subtitleLanguageLabel(code: String?): String =
    SUBTITLE_LANGUAGES.firstOrNull { it.first == code }?.second ?: code ?: "Off"

/** Settings → Downloads. */
@Composable
fun DownloadSettingsScreen(onBack: () -> Unit) {
    val store = koinInject<SettingsStore>()
    val scope = rememberCoroutineScope()
    val settings by store.downloads.collectAsStateWithLifecycle(DownloadSettings())
    var picker by remember { mutableStateOf(false) }
    fun edit(t: (DownloadSettings) -> DownloadSettings) {
        scope.launch { store.updateDownloads(t) }
    }

    SettingsSubScreen("Downloads", onBack) {
        UGroup(footer = "Queued downloads wait until these conditions are met.") {
            UListRow("Wi-Fi only", trailing = {
                UToggle(checked = settings.wifiOnly, onCheckedChange = { on -> edit { it.copy(wifiOnly = on) } })
            })
            USeparator()
            UListRow("While charging", trailing = {
                UToggle(checked = settings.whileChargingOnly, onCheckedChange = { on -> edit { it.copy(whileChargingOnly = on) } })
            })
        }
        UGroup {
            UListRow("Default subtitles", value = subtitleLanguageLabel(settings.defaultSubtitleLang), onClick = { picker = true })
        }
        UGroup(footer = "Shows every format, codec and bitrate in the format sheet.") {
            UListRow("Advanced mode", trailing = {
                UToggle(checked = settings.advancedMode, onCheckedChange = { on -> edit { it.copy(advancedMode = on) } })
            })
        }
    }

    if (picker) {
        USheet(onDismiss = { picker = false }) {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                UGroup(label = "Default subtitles", modifier = Modifier.padding(16.dp)) {
                    SUBTITLE_LANGUAGES.forEachIndexed { i, (code, label) ->
                        if (i > 0) USeparator()
                        UListRow(
                            title = label,
                            trailing = {
                                if (settings.defaultSubtitleLang == code) {
                                    Icon(UIcons.Check, contentDescription = "Selected", tint = UnchukoTheme.colors.accent,
                                        modifier = Modifier.size(18.dp))
                                }
                            },
                            onClick = {
                                picker = false
                                edit { it.copy(defaultSubtitleLang = code) }
                            },
                        )
                    }
                }
            }
        }
    }
}

/** Settings → Smart presets: each site's remembered "My usual", with Remove. */
@Composable
fun SmartPresetsScreen(onBack: () -> Unit) {
    val dao = koinInject<PresetDao>()
    val scope = rememberCoroutineScope()
    val rows by remember(dao) { dao.observeAll() }.collectAsStateWithLifecycle(emptyList())

    SettingsSubScreen("Smart presets", onBack) {
        if (rows.isEmpty()) {
            Text(
                "No presets yet. Unchuko remembers what you pick for each site.",
                style = UnchukoTheme.type.subhead,
                color = UnchukoTheme.colors.label2,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        } else {
            UGroup(footer = "The format sheet offers “My usual” for these sites.") {
                rows.forEachIndexed { i, row ->
                    if (i > 0) USeparator()
                    PresetRow(row) { scope.launch { dao.delete(row.site) } }
                }
            }
        }
    }
}

@Composable
private fun PresetRow(row: SitePreset, onRemove: () -> Unit) {
    val colors = UnchukoTheme.colors
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(siteDisplayName(row.site), style = UnchukoTheme.type.body, color = colors.label)
            Text(PresetResolver.labelOf(row) ?: "Unreadable preset", style = UnchukoTheme.type.footnote, color = colors.label2)
        }
        Text(
            "Remove",
            style = UnchukoTheme.type.body,
            color = colors.danger,
            modifier = Modifier.clickable(onClick = onRemove).padding(vertical = 6.dp),
        )
    }
}
