package app.unchuko.sheet

import android.content.Context
import android.net.Uri
import android.provider.BaseColumns
import app.unchuko.data.dao.LibraryDao
import app.unchuko.data.dao.findByMediaIdsChunked
import app.unchuko.data.entities.LibraryItem
import app.unchuko.engine.mediaSiteGroup
import app.unchuko.engine.normalizedMediaUrl
import app.unchuko.engine.siteKey
import app.unchuko.engine.youtubeVideoId
import app.unchuko.library.ImportRules
import java.io.File

/** Why a shared link (or playlist entry) is already covered: its file is in the library, or a task is on it. */
enum class AlreadyHave(val rowLabel: String) {
    Downloaded("Already downloaded"),
    Downloading("Downloading"),
}

/** One link to check: its URL and the extractor's media id ("" when the listing has none). */
data class MediaRef(val url: String, val id: String)

/**
 * "Already in your library" for the share sheet. Same media = same (site group, media id), every YouTube host
 * being one group ([mediaSiteGroup]); without an id, the same [normalizedMediaUrl]. Never the title.
 *
 * Counts: library items, hidden ones included, whose file still exists ([fileExists], asked only for matched
 * rows), and tasks still Queued / Running / Paused. Returns indexes into the refs only: nothing about a matched
 * item (a hidden item's title above all) leaves this class.
 *
 * One chunked DB lookup ([findByMediaIdsChunked]) plus one task query per call. Blocking (DB, file checks):
 * call it off the main thread.
 */
class LibraryMatcher(
    private val library: LibraryDao,
    private val activeTaskUrls: suspend () -> List<String>,
    private val fileExists: (LibraryItem) -> Boolean,
) {
    suspend fun match(refs: List<MediaRef>, fallbackSiteKey: String?): Map<Int, AlreadyHave> {
        if (refs.isEmpty()) return emptyMap()
        val keys = refs.map { keyOf(it.url, it.id, fallbackSiteKey) }

        // By id where the entry has one (one key per entry: 500 entries = one query); by sourceUrl otherwise.
        val items = library.findByMediaIdsChunked(
            ids = keys.mapNotNull { it.id },
            urls = refs.filterIndexed { i, _ -> keys[i].id == null }.map { it.url },
        )
        val itemsById = HashMap<Pair<String, String>, MutableList<LibraryItem>>()
        val itemsByUrl = HashMap<String, MutableList<LibraryItem>>()
        for (item in items) {
            val group = mediaSiteGroup(item.site)
            itemsById.getOrPut(group to item.mediaId) { mutableListOf() } += item
            // Imports without a URL carry the placeholder site; their file-name id is a YouTube id in practice.
            if (item.site == ImportRules.IMPORTED_SITE) itemsById.getOrPut(YOUTUBE to item.mediaId) { mutableListOf() } += item
            listOfNotNull(normalizedMediaUrl(item.sourceUrl), normalizedMediaUrl(item.mediaId)).toSet().forEach {
                itemsByUrl.getOrPut(it) { mutableListOf() } += item
            }
        }
        val exists = HashMap<Long, Boolean>()
        fun anyExists(candidates: List<LibraryItem>?) =
            candidates?.any { exists.getOrPut(it.id) { runCatching { fileExists(it) }.getOrDefault(false) } } == true

        val taskIds = HashSet<Pair<String, String>>()
        val taskUrls = HashSet<String>()
        for (url in activeTaskUrls()) {
            val k = keyOf(url, "", null)
            k.id?.let { taskIds += k.group to it }
            k.url?.let { taskUrls += it }
        }

        val result = HashMap<Int, AlreadyHave>()
        keys.forEachIndexed { i, k ->
            val inLibrary = (k.id != null && anyExists(itemsById[k.group to k.id])) ||
                (k.url != null && anyExists(itemsByUrl[k.url]))
            val downloading = (k.id != null && (k.group to k.id) in taskIds) || (k.url != null && k.url in taskUrls)
            when {
                inLibrary -> result[i] = AlreadyHave.Downloaded
                downloading -> result[i] = AlreadyHave.Downloading
            }
        }
        return result
    }

    private data class Key(val group: String, val id: String?, val url: String?)

    private fun keyOf(url: String, id: String, fallbackSiteKey: String?): Key {
        val site = if (url.contains("://")) siteKey(url) else fallbackSiteKey.orEmpty()
        val group = mediaSiteGroup(site)
        val mediaId = id.ifBlank { null } ?: youtubeVideoId(url)
        return Key(group, mediaId, normalizedMediaUrl(url))
    }

    companion object {
        private const val YOUTUBE = "youtube"

        /**
         * Does [item]'s file still exist? content:// (MediaStore row, imported document): a one-column query;
         * a hidden item's private path: File.exists. Any failure counts as gone (the entry stays checked).
         */
        fun androidFileExists(context: Context): (LibraryItem) -> Boolean = { item ->
            val uri = Uri.parse(item.contentUri)
            if (uri.scheme == "content") {
                context.contentResolver.query(uri, arrayOf(BaseColumns._ID), null, null, null)
                    ?.use { it.moveToFirst() } ?: false
            } else {
                File(uri.path ?: item.contentUri).exists()
            }
        }
    }
}
