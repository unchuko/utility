package app.unchuko.library

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.Metadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.MetadataRetriever
import androidx.media3.extractor.metadata.id3.CommentFrame
import androidx.media3.extractor.metadata.id3.TextInformationFrame
import androidx.media3.extractor.metadata.id3.UrlLinkFrame
import androidx.media3.extractor.metadata.vorbis.VorbisComment
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Tags yt-dlp's `--embed-metadata` writes that MediaMetadataRetriever doesn't expose: the source page URL
 * (mp4/m4a `©cmt`, ID3 `COMM` and `TXXX:purl`, Vorbis `COMMENT`/`PURL`) and the genre.
 */
@OptIn(UnstableApi::class)
data class EmbeddedTags(val sourceUrl: String? = null, val genre: String? = null) {
    companion object {
        private val URL_KEYS = setOf("comment", "purl")

        /** User-defined, official audio file and official audio source URL frames; not artist/label/payment links. */
        private val URL_FRAMES = setOf("WXXX", "WOAF", "WOAS")

        /** Pure mapping from Media3 metadata entries (unit-tested). The first plain http(s) URL wins. */
        @OptIn(UnstableApi::class)
        fun from(entries: List<Metadata.Entry>): EmbeddedTags {
            val urls = mutableListOf<String>()
            var genre: String? = null
            for (e in entries) {
                when (e) {
                    is CommentFrame -> urls += e.text
                    is UrlLinkFrame -> if (e.id in URL_FRAMES) urls += e.url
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

        /** Media3 doesn't surface Matroska tags (webm/mkv/mka), so reading those is wasted work. */
        private val NO_TAGS_EXT = setOf("webm", "mkv", "mka")

        fun readable(name: String): Boolean = ImportRules.extension(name) !in NO_TAGS_EXT
    }
}

/**
 * Tag reads for one import run. Skips files whose tags Media3 can't read, waits at most [timeoutMs] per file,
 * and after the first timeout stops reading for the rest of the run: a stalled Media3 read keeps one of its
 * few shared retrieval slots busy, so every later read would queue behind it.
 */
class RunTagReader(
    private val timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    private val read: suspend (uri: String) -> EmbeddedTags?,
) {
    var gaveUp: Boolean = false
        private set

    private class Box(val tags: EmbeddedTags?)

    suspend fun tagsFor(name: String, uri: String): EmbeddedTags? {
        if (gaveUp || !EmbeddedTags.readable(name)) return null
        val done = withTimeoutOrNull(timeoutMs) { Box(read(uri)) }
        if (done == null) gaveUp = true
        return done?.tags
    }

    companion object {
        const val DEFAULT_TIMEOUT_MS = 2_500L
    }
}

/**
 * Reads [EmbeddedTags] with Media3's MetadataRetriever; null when the file can't be parsed. Suspends
 * (cancellable) instead of blocking; cancelling cancels the Media3 future.
 */
@OptIn(UnstableApi::class)
suspend fun readEmbeddedTags(context: Context, uri: Uri): EmbeddedTags? = try {
    val future = MetadataRetriever.retrieveMetadata(context, MediaItem.fromUri(uri))
    val groups = suspendCancellableCoroutine { cont ->
        cont.invokeOnCancellation { future.cancel(true) }
        future.addListener({
            try {
                cont.resume(future.get())
            } catch (e: Exception) {
                cont.resumeWithException(e)
            }
        }, Runnable::run)
    }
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

