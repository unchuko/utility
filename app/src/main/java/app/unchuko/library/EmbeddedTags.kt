package app.unchuko.library

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.Metadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.MetadataRetriever
import androidx.media3.extractor.metadata.flac.VorbisComment
import androidx.media3.extractor.metadata.id3.CommentFrame
import androidx.media3.extractor.metadata.id3.TextInformationFrame
import androidx.media3.extractor.metadata.id3.UrlLinkFrame
import kotlinx.coroutines.CancellationException
import java.util.concurrent.TimeUnit

/**
 * Tags yt-dlp's `--embed-metadata` writes that MediaMetadataRetriever doesn't expose: the source page URL
 * (mp4/m4a `©cmt`, ID3 `COMM` and `TXXX:purl`, Vorbis `COMMENT`/`PURL`) and the genre.
 */
@OptIn(UnstableApi::class)
data class EmbeddedTags(val sourceUrl: String? = null, val genre: String? = null) {
    companion object {
        private val URL_KEYS = setOf("comment", "purl")

        /** Pure mapping from Media3 metadata entries (unit-tested). The first plain http(s) URL wins. */
        @OptIn(UnstableApi::class)
        fun from(entries: List<Metadata.Entry>): EmbeddedTags {
            val urls = mutableListOf<String>()
            var genre: String? = null
            for (e in entries) {
                when (e) {
                    is CommentFrame -> urls += e.text
                    is UrlLinkFrame -> urls += e.url
                    is TextInformationFrame -> when {
                        e.id == "TCON" -> genre = genre ?: e.values.firstOrNull()
                        e.description?.lowercase() in URL_KEYS -> urls += e.values
                    }
                    is VorbisComment -> when (e.key.lowercase()) {
                        in URL_KEYS -> urls += e.value
                        "genre" -> genre = genre ?: e.value
                    }
                }
            }
            return EmbeddedTags(
                sourceUrl = urls.firstNotNullOfOrNull(::plainUrl),
                genre = genre?.trim()?.takeIf { it.isNotEmpty() },
            )
        }

        private val urlPattern = Regex("""https?://\S+""")

        /** The value when it is just a URL (not a description that happens to contain one). */
        fun plainUrl(value: String): String? = value.trim().takeIf { urlPattern.matches(it) }
    }
}

/** Reads [EmbeddedTags] with Media3's MetadataRetriever; null when the file can't be parsed (e.g. webm/mkv tags). */
@OptIn(UnstableApi::class)
fun readEmbeddedTags(context: Context, uri: Uri): EmbeddedTags? = try {
    val groups = MetadataRetriever.retrieveMetadata(context, MediaItem.fromUri(uri)).get(10, TimeUnit.SECONDS)
    val entries = mutableListOf<Metadata.Entry>()
    for (g in 0 until groups.length) {
        val group = groups[g]
        for (t in 0 until group.length) {
            val metadata = group.getFormat(t).metadata ?: continue
            for (i in 0 until metadata.length()) entries += metadata[i]
        }
    }
    EmbeddedTags.from(entries).takeIf { it.sourceUrl != null || it.genre != null }
} catch (e: CancellationException) {
    throw e
} catch (_: Exception) {
    null
}
