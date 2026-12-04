package app.unchuko.player

import androidx.core.net.toUri
import androidx.media3.common.MediaMetadata
import app.unchuko.data.entities.LibraryItem
import app.unchuko.engine.siteDisplayName

/** Title the media session shows for hidden items. */
const val HIDDEN_TITLE = "Unchuko"

/**
 * Media-session metadata (notification, lock screen, Bluetooth, other controllers) for [item]. Hidden items
 * expose nothing: generic title, no artist, no artwork (so no remote artwork fetch either, Ruling R26).
 */
fun metadataFor(item: LibraryItem): MediaMetadata =
    if (item.isHidden) {
        MediaMetadata.Builder().setTitle(HIDDEN_TITLE).build()
    } else {
        MediaMetadata.Builder()
            .setTitle(item.title)
            .setArtist(item.uploader ?: siteDisplayName(item.site))
            .setArtworkUri(artworkFor(item)?.toUri())
            .build()
    }

/**
 * Artwork model for in-app UI and the tint. Hidden items never load remote artwork (Ruling R26); visible
 * items may use the media site's CDN thumbnail (Ruling R14).
 */
fun artworkFor(item: LibraryItem): String? = if (item.isHidden) null else item.thumbnailUri

/** Mini bar title and subtitle: hidden items show only [HIDDEN_TITLE] (no uploader or site), like the session. */
fun miniBarText(item: LibraryItem): Pair<String, String?> =
    if (item.isHidden) HIDDEN_TITLE to null else item.title to (item.uploader ?: siteDisplayName(item.site))
