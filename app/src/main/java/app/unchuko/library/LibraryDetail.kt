package app.unchuko.library

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.unchuko.data.entities.LibraryItem
import app.unchuko.data.entities.MediaKind
import app.unchuko.design.UIcons
import app.unchuko.design.UnchukoTheme
import app.unchuko.design.components.UGroup
import app.unchuko.design.components.UListRow
import app.unchuko.design.components.USeparator
import app.unchuko.design.components.USheet
import app.unchuko.download.HiddenStore
import app.unchuko.download.SubtitleStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/** Hide via [HiddenStore]; delete through the ContentResolver (or the private file for hidden items). */
class AndroidLibraryFileOps(
    private val context: Context,
    private val hiddenStore: HiddenStore,
    private val subtitles: SubtitleStore? = null,
) : LibraryFileOps {
    override suspend fun hide(item: LibraryItem): LibraryItem = hiddenStore.hide(item)

    override suspend fun deleteFile(item: LibraryItem) = withContext(Dispatchers.IO) {
        val uri = Uri.parse(item.contentUri)
        if (uri.scheme == "content") {
            // MediaStore row, or an imported SAF document (needs the persisted write grant; without it this
            // throws SecurityException and the item stays). Throws if we no longer own a MediaStore row.
            val remover = app.unchuko.download.AndroidContentRemover(context)
            // Path-style document id ("primary:Movies/Unchuko/<name>"): its last segment is the file name.
            val name = (uri.lastPathSegment ?: "").substringAfterLast('/').substringAfterLast(':')
            app.unchuko.download.removeContentAndSidecar(remover, item.contentUri, name)
        } else {
            val file = File(uri.path ?: item.contentUri)
            if (!file.delete() && file.exists()) throw IOException("Couldn't delete ${file.name}")
        }
        subtitles?.delete(item.id)
        // A poster we generated on import (only files under filesDir/thumbs; remote/content thumbnails untouched).
        // Hide keeps it: hidden items' artwork is masked, and unhide keeps thumbnailUri as is.
        runCatching { ImportThumbs.ownedPoster(item.thumbnailUri, ImportThumbs.thumbsDir(context.filesDir))?.delete() }
        Unit
    }
}

/** ACTION_SEND for the media file itself, with a read grant for the receiving app. */
fun shareFile(context: Context, item: LibraryItem) {
    val uri = Uri.parse(item.contentUri)
    if (uri.scheme != "content") return // hidden (private) files are never shared
    val type = context.contentResolver.getType(uri)
        ?: if (item.kind == MediaKind.Audio) "audio/*" else "video/*"
    val send = Intent(Intent.ACTION_SEND)
        .setType(type)
        .putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    try {
        context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: ActivityNotFoundException) {
        // No app can receive it; nothing to do.
    }
}

/** Long-press menu: Play, Play audio only, Hide, Delete, Share file. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryItemMenu(
    item: LibraryItem,
    onDismiss: () -> Unit,
    onPlay: () -> Unit,
    onPlayAudio: () -> Unit,
    onHide: () -> Unit,
    onDelete: () -> Unit,
    onShare: () -> Unit,
) {
    val colors = UnchukoTheme.colors
    USheet(onDismiss = onDismiss, skipPartiallyExpanded = true) {
        Column(Modifier.padding(horizontal = 16.dp).padding(top = 16.dp, bottom = 16.dp).navigationBarsPadding()) {
            Text(
                item.title,
                style = UnchukoTheme.type.headline,
                color = colors.label,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 16.dp, bottom = 12.dp),
            )
            UGroup {
                MenuRow("Play", UIcons.Play, colors.accent) { onDismiss(); onPlay() }
                USeparator()
                MenuRow("Play audio only", UIcons.Music, colors.accent) { onDismiss(); onPlayAudio() }
                USeparator()
                MenuRow("Hide", UIcons.EyeOff, colors.label2) { onDismiss(); onHide() }
                USeparator()
                MenuRow("Delete", UIcons.Trash, colors.danger) { onDismiss(); onDelete() }
                USeparator()
                MenuRow("Share file", UIcons.Link, colors.success) { onDismiss(); onShare() }
            }
        }
    }
}

@Composable
private fun MenuRow(
    title: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tile: androidx.compose.ui.graphics.Color,
    onClick: () -> Unit,
) {
    UListRow(title = title, icon = icon, tileColor = tile, trailing = {}, onClick = onClick)
}
