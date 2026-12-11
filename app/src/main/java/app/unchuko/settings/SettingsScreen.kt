package app.unchuko.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.unchuko.BuildConfig
import app.unchuko.appearance.displayName
import app.unchuko.data.dao.LibraryDao
import app.unchuko.data.dao.PresetDao
import app.unchuko.data.dao.SiteDao
import app.unchuko.data.settings.LockSettings
import app.unchuko.data.settings.SettingsStore
import app.unchuko.data.settings.ThemeSettings
import app.unchuko.design.UIcons
import app.unchuko.design.UnchukoTheme
import app.unchuko.design.components.CollapsingLargeTitleScaffold
import app.unchuko.design.components.UGroup
import app.unchuko.design.components.UListRow
import app.unchuko.design.components.USeparator
import app.unchuko.engine.MediaEngine
import app.unchuko.engine.UpdateOutcome
import app.unchuko.lock.isActive
import app.unchuko.ui.AppIconTile
import app.unchuko.ui.LocalBottomInset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject

/** Where each Settings row leads. Home Server and Send to TV are hidden in v1. */
class SettingsNav(
    val appearance: () -> Unit,
    val downloads: () -> Unit,
    val smartPresets: () -> Unit,
    val privacy: () -> Unit,
    val signedInSites: () -> Unit,
    val hiddenItems: () -> Unit,
    val ytDlp: () -> Unit,
    val about: () -> Unit,
)

/** App card subtitle: "yt-dlp <v> · Up to date" once a check in this session says so. */
fun ytDlpCardLine(version: String?, last: UpdateOutcome?): String {
    val v = "yt-dlp ${version ?: "—"}"
    return when (last) {
        UpdateOutcome.UpToDate, is UpdateOutcome.Updated -> "$v · Up to date"
        else -> v
    }
}

/** Figma "08 Settings". */
@Composable
fun SettingsScreen(nav: SettingsNav) {
    val store = koinInject<SettingsStore>()
    val presets = koinInject<PresetDao>()
    val sites = koinInject<SiteDao>()
    val library = koinInject<LibraryDao>()
    val engine = koinInject<MediaEngine>()
    val ytStatus = koinInject<YtDlpStatus>()

    val theme by store.theme.collectAsStateWithLifecycle(ThemeSettings())
    val lock by store.lock.collectAsStateWithLifecycle(LockSettings())
    val presetCount by remember(presets) { presets.observeAll().map { it.size } }.collectAsStateWithLifecycle(0)
    val siteCount by remember(sites) { sites.observe().map { it.size } }.collectAsStateWithLifecycle(0)
    val hiddenCount by remember(library) { library.observeHidden().map { it.size } }.collectAsStateWithLifecycle(0)
    val importer = koinInject<app.unchuko.library.LibraryImporter>()
    val importState by importer.state.collectAsStateWithLifecycle()
    val importBusy = importState is app.unchuko.library.ImportState.Scanning ||
        importState is app.unchuko.library.ImportState.Importing
    val importLauncher = app.unchuko.library.rememberImportLauncher()
    // The summary in the footer is seen once: leaving Settings clears it (a running import is kept).
    androidx.compose.runtime.DisposableEffect(importer) { onDispose { importer.dismiss() } }
    val lastCheck by ytStatus.lastCheck.collectAsStateWithLifecycle()
    val last = lastCheck?.outcome
    var version by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(last) { version = withContext(Dispatchers.IO) { engine.ytDlpVersion() } }

    val colors = UnchukoTheme.colors
    val scroll = rememberScrollState()
    CollapsingLargeTitleScaffold(title = "Settings", scrollState = scroll) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(scroll)
                .padding(start = 16.dp, end = 16.dp, top = 8.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(colors.surface).padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                AppIconTile(52.dp, icon = app.unchuko.appearance.AppIcon.fromKey(theme.appIcon))
                Column {
                    Text("Unchuko ${BuildConfig.VERSION_NAME}", style = UnchukoTheme.type.headline, color = colors.label)
                    Text(ytDlpCardLine(version, last), style = UnchukoTheme.type.subhead, color = colors.label2)
                }
            }
            UGroup {
                UListRow("Appearance", value = theme.accent.displayName(), icon = UIcons.Palette,
                    tileColor = Color(0xFF5856D6), onClick = nav.appearance)
                USeparator()
                UListRow("Downloads", value = "Best", icon = UIcons.Download,
                    tileColor = Color(0xFF0A84FF), onClick = nav.downloads)
                USeparator()
                UListRow("Smart presets", value = presetCount.toString(), icon = UIcons.Sparkles,
                    tileColor = Color(0xFFFF9500), onClick = nav.smartPresets)
            }
            // After one folder, "Also import …" is its own row that opens the picker at the other folder.
            val finished = importState as? app.unchuko.library.ImportState.Finished
            val next = finished?.next
            val hint = finished?.hint?.takeIf { next != null }
            UGroup(
                footer = (if (hint != null) importState.summary else importState.label)
                    ?: "Pick Movies/Unchuko or Music/Unchuko to bring back downloads from before a reinstall.",
            ) {
                // Opens at Movies/Unchuko; any folder can be picked from there.
                UListRow("Import existing downloads", icon = UIcons.Download, tileColor = Color(0xFF34C759),
                    onClick = if (importBusy) null else { { importLauncher(app.unchuko.data.entities.MediaKind.Video) } })
                if (hint != null && next != null) {
                    USeparator()
                    UListRow(hint, icon = UIcons.Download, tileColor = Color(0xFF34C759),
                        onClick = { importLauncher(next) })
                }
            }
            UGroup {
                UListRow("Privacy & Security", value = if (lock.isActive) "On" else "Off", icon = UIcons.Lock,
                    tileColor = Color(0xFF34C759), onClick = nav.privacy)
                USeparator()
                UListRow("Signed-in sites", value = siteCount.toString(), icon = UIcons.Globe,
                    tileColor = Color(0xFF30B0C7), onClick = nav.signedInSites)
                USeparator()
                UListRow("Hidden items", value = hiddenCount.toString(), icon = UIcons.EyeOff,
                    tileColor = Color(0xFF8E8E93), onClick = nav.hiddenItems)
            }
            UGroup {
                UListRow("yt-dlp", value = "Stable", icon = UIcons.Retry,
                    tileColor = Color(0xFFFF2D55), onClick = nav.ytDlp)
                USeparator()
                UListRow("About", icon = UIcons.Info, tileColor = Color(0xFF8E8E93), onClick = nav.about)
            }
            Spacer(Modifier.height(24.dp + LocalBottomInset.current))
        }
    }
}
