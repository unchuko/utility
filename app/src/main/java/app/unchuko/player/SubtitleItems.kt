package app.unchuko.player

import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import app.unchuko.download.SubtitleStore

/**
 * Attaches VTT subtitle configurations to a [MediaItem] based on what's stored for its item ID.
 * Returns the same item unchanged if it has no numeric mediaId or no stored subtitles.
 */
fun withSubtitles(item: MediaItem, store: SubtitleStore): MediaItem {
    val id = item.mediaId?.toLongOrNull() ?: return item
    val langs = store.languages(id)
    if (langs.isEmpty()) return item

    val subtitleConfigs = langs.mapNotNull { lang ->
        val file = store.file(id, lang) ?: return@mapNotNull null
        MediaItem.SubtitleConfiguration.Builder(Uri.fromFile(file))
            .setMimeType(MimeTypes.TEXT_VTT)
            .setLanguage(lang)
            .setId(lang)
            .setSelectionFlags(0)
            .build()
    }

    if (subtitleConfigs.isEmpty()) return item

    return item.buildUpon()
        .setSubtitleConfigurations(subtitleConfigs)
        .build()
}
