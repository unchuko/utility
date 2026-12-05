package app.unchuko.library

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.unchuko.design.UnchukoTheme
import org.koin.compose.koinInject

/** Opens the folder picker (starting in Movies/Unchuko) and imports what the user picks. */
@Composable
fun rememberImportLauncher(onUnavailable: () -> Unit = {}): () -> Unit {
    val importer = koinInject<LibraryImporter>()
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        if (tree != null) importer.start(tree)
    }
    return remember(launcher) {
        {
            try {
                launcher.launch(LibraryImporter.initialUri())
            } catch (_: ActivityNotFoundException) {
                onUnavailable()
            }
        }
    }
}

/** One-time banner on an empty Library: "Found earlier downloads? Import them". */
@Composable
fun ImportBanner() {
    val importer = koinInject<LibraryImporter>()
    val empty by importer.libraryEmpty.collectAsStateWithLifecycle(initialValue = false)
    val state by importer.state.collectAsStateWithLifecycle()
    var dismissed by remember { mutableStateOf(importer.bannerDismissed) }
    val launch = rememberImportLauncher()
    val label = state.label
    if (label != null) {
        // Progress ("Imported 12 of 40"), then the final summary / error with a ✕ to clear it.
        val finished = state is ImportState.Finished || state is ImportState.Failed
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = UnchukoTheme.type.footnote, color = UnchukoTheme.colors.label2,
                modifier = Modifier.weight(1f))
            if (finished) {
                TextButton(onClick = importer::dismiss) { Text("✕", color = UnchukoTheme.colors.label2) }
            }
        }
        return
    }
    if (!empty || dismissed) return
    val colors = UnchukoTheme.colors
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(colors.surface)
            .padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("Found earlier downloads? Import them", style = UnchukoTheme.type.subhead, color = colors.label,
            modifier = Modifier.weight(1f))
        TextButton(onClick = launch) { Text("Import", color = colors.accent) }
        TextButton(onClick = {
            importer.bannerDismissed = true
            dismissed = true
        }) { Text("Not now", color = colors.label2) }
    }
}
