package app.unchuko.sheet

import android.content.Context
import android.provider.BaseColumns
import androidx.core.net.toUri
import app.unchuko.data.dao.LibraryDao
import app.unchuko.data.dao.SQL_IN_CHUNK
import app.unchuko.data.dao.findByMediaIdsChunked
import app.unchuko.data.entities.LibraryItem
import app.unchuko.engine.isKnownMediaGroup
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
 * "Already in your library" for the share sheet. Same media = same (site group, media id), short hosts and
 * every YouTube host joining their site's group ([mediaSiteGroup]); or the same [normalizedMediaUrl]. On a site
 * outside the known media sites ([isKnownMediaGroup], e.g. a generic page whose "id" is a file name) both must
 * agree, and tasks (URL only) don't count. Never the title.
 *
 * Counts: library items, hidden ones included, whose file still exists ([filesExist]: ONE batched call with
 * every matched row, never the unmatched ones), and tasks still Queued / Running / Paused. Returns indexes
 * into the refs only: nothing about a matched item (a hidden item's title above all) leaves this class.
 *
 * One chunked DB lookup ([findByMediaIdsChunked]) plus one task query per call. Blocking (DB, file checks):
 * call it off the main thread.
 */
class LibraryMatcher(
    private val library: LibraryDao,
    private val activeTaskUrls: suspend () -> List<String>,
    /** Ids of the given items whose files still exist. Called once per [match], only with matched items. */
    private val filesExist: (List<LibraryItem>) -> Set<Long>,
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
        val candidates = keys.map { k ->
            val byId = k.id?.let { itemsById[k.group to it] }.orEmpty()
            val byUrl = k.url?.let { itemsByUrl[it] }.orEmpty()
            if (isKnownMediaGroup(k.group)) (byId + byUrl).distinctBy { it.id } else byId.filter { it in byUrl }
        }
        val matched = candidates.flatten().distinctBy { it.id }
        val existing = if (matched.isEmpty()) emptySet() else runCatching { filesExist(matched) }.getOrDefault(emptySet())

        val taskIds = HashSet<Pair<String, String>>()
        val taskUrls = HashSet<String>()
        for (url in activeTaskUrls()) {
            val k = keyOf(url, "", null)
            k.id?.let { taskIds += k.group to it }
            k.url?.let { taskUrls += it }
        }

        val result = HashMap<Int, AlreadyHave>()
        keys.forEachIndexed { i, k ->
            val inLibrary = candidates[i].any { it.id in existing }
            val downloading = isKnownMediaGroup(k.group) &&
                ((k.id != null && (k.group to k.id) in taskIds) || (k.url != null && k.url in taskUrls))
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

    /** Items split for a batched existence check: MediaStore rows by collection, other content://, plain files. */
    data class Batches(
        /** `content://media/external/video/media` → (item, MediaStore row id). */
        val byCollection: Map<String, List<Pair<LibraryItem, Long>>>,
        /** Other content:// (imported documents): one-row query each. */
        val otherContent: List<LibraryItem>,
        /** Hidden items' private paths: File.exists. */
        val files: List<LibraryItem>,
    )

    companion object {
        private const val YOUTUBE = "youtube"
        private val MEDIA_STORE_ROW = Regex("^(content://media/[^?#]+)/(\\d+)$")

        fun batches(items: List<LibraryItem>): Batches {
            val byCollection = LinkedHashMap<String, MutableList<Pair<LibraryItem, Long>>>()
            val other = mutableListOf<LibraryItem>()
            val files = mutableListOf<LibraryItem>()
            for (item in items) {
                val m = MEDIA_STORE_ROW.find(item.contentUri)
                when {
                    m != null -> byCollection.getOrPut(m.groupValues[1]) { mutableListOf() } += item to m.groupValues[2].toLong()
                    item.contentUri.startsWith("content://") -> other += item
                    else -> files += item
                }
            }
            return Batches(byCollection, other, files)
        }

        /**
         * Which items' files still exist, batched: one `_id IN (…)` query per MediaStore collection (at most
         * [SQL_IN_CHUNK] ids each), File.exists for hidden private paths, a one-row query only for other
         * content:// (imported documents). Any failure counts as gone (the entry stays checked).
         */
        fun androidFilesExist(context: Context): (List<LibraryItem>) -> Set<Long> = { items ->
            val resolver = context.contentResolver
            val found = HashSet<Long>()
            val b = batches(items)
            b.files.forEach { if (File(it.contentUri.toUri().path ?: it.contentUri).exists()) found += it.id }
            b.byCollection.forEach { (collection, rows) ->
                rows.chunked(SQL_IN_CHUNK).forEach { chunk ->
                    val byRow = chunk.groupBy({ it.second }, { it.first.id })
                    val selection = "${BaseColumns._ID} IN (${chunk.joinToString(",") { "?" }})"
                    val args = chunk.map { it.second.toString() }.toTypedArray()
                    runCatching {
                        resolver.query(collection.toUri(), arrayOf(BaseColumns._ID), selection, args, null)
                            ?.use { c -> while (c.moveToNext()) byRow[c.getLong(0)]?.let { found += it } }
                    }
                }
            }
            b.otherContent.forEach { item ->
                val exists = runCatching {
                    resolver.query(item.contentUri.toUri(), arrayOf(BaseColumns._ID), null, null, null)
                        ?.use { it.moveToFirst() } ?: false
                }.getOrDefault(false)
                if (exists) found += item.id
            }
            found
        }
    }
}
