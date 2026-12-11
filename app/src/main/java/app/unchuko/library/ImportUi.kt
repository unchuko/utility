package app.unchuko.library

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.unchuko.data.entities.MediaKind
import app.unchuko.design.UnchukoTheme
import org.koin.compose.koinInject

/**
 * Opens the folder picker at a kind's folder (Movies/Unchuko for videos, Music/Unchuko for music) and imports
 * what the user picks; that kind's banner is then dismissed.
 */
@Composable
fun rememberImportLauncher(onUnavailable: () -> Unit = {}): (MediaKind) -> Unit {
    val importer = koinInject<LibraryImporter>()
    var pending by rememberSaveable { mutableStateOf(MediaKind.Video) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        if (tree != null) importer.start(tree, pending)
    }
    return remember(launcher) {
        { kind ->
            pending = kind
            try {
                launcher.launch(LibraryImporter.initialUri(kind))
            } catch (_: ActivityNotFoundException) {
                onUnavailable()
            }
        }
    }
}

/** Banner copy for an empty segment. */
internal fun importBannerText(kind: MediaKind): String = when (kind) {
    MediaKind.Video -> "Found earlier downloads? Import them"
    MediaKind.Audio -> "Bring your music back: import Music/Unchuko"
}

/**
 * One-time banner on an empty Videos or Music segment ([kind]), each dismissed on its own. While an import runs
 * it shows the progress, then the summary; an "Also import …" hint there opens the picker at the other folder.
 */
@Composable
fun ImportBanner(kind: MediaKind) {
    val importer = koinInject<LibraryImporter>()
    val empty by remember(importer, kind) { importer.libraryEmpty(kind) }.collectAsStateWithLifecycle(initialValue = false)
    val state by importer.state.collectAsStateWithLifecycle()
    val dismissedKinds by importer.dismissedBanners.collectAsStateWithLifecycle()
    val launch = rememberImportLauncher()
    val colors = UnchukoTheme.colors
    val s = state
    val next = (s as? ImportState.Finished)?.next
    val hint = (s as? ImportState.Finished)?.hint
    val label = if (next != null && hint != null) s.summary else s.label
    if (label != null) {
        // Progress ("Imported 12 of 40"), then the final summary / error with a ✕ to clear it.
        val finished = s is ImportState.Finished || s is ImportState.Failed
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = UnchukoTheme.type.footnote, color = colors.label2,
                modifier = Modifier.weight(1f))
            if (next != null && hint != null) {
                TextButton(onClick = { launch(next) }) { Text(hint, color = colors.accent) }
            }
            if (finished) {
                TextButton(onClick = importer::dismiss, modifier = Modifier.semantics { contentDescription = "Dismiss" }) {
                    Text("✕", color = colors.label2, modifier = Modifier.clearAndSetSemantics { })
                }
            }
        }
        return
    }
    if (!empty || kind in dismissedKinds) return
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(colors.surface)
            .padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(importBannerText(kind), style = UnchukoTheme.type.subhead, color = colors.label,
            modifier = Modifier.weight(1f))
        TextButton(onClick = { launch(kind) }) { Text("Import", color = colors.accent) }
        TextButton(onClick = { importer.dismissBanner(kind) }) { Text("Not now", color = colors.label2) }
    }
}
