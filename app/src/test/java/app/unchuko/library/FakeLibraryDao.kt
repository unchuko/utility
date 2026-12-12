package app.unchuko.library

import app.unchuko.data.dao.LibraryDao
import app.unchuko.data.entities.LibraryItem
import app.unchuko.data.entities.MediaKind
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

/** In-memory LibraryDao mirroring the Room queries. */
open class FakeLibraryDao(initial: List<LibraryItem> = emptyList()) : LibraryDao {
    val items = MutableStateFlow(initial)
    private var nextId = (initial.maxOfOrNull { it.id } ?: 0) + 1

    override fun observeVisible(kind: MediaKind?, site: String?, query: String?): Flow<List<LibraryItem>> =
        items.map { all ->
            all.filter {
                !it.isHidden &&
                    (kind == null || it.kind == kind) &&
                    (site == null || it.site == site) &&
                    (query == null || it.title.contains(query, ignoreCase = true))
            }.sortedByDescending { it.addedAt }
        }

    override fun observeRecent(limit: Int): Flow<List<LibraryItem>> =
        observeVisible(null, null, null).map { it.take(limit) }

    override fun observeContinueWatching(limit: Int): Flow<List<LibraryItem>> =
        observeVisible(null, null, null).map { all -> all.filter { it.resumePositionMs > 0 }.take(limit) }

    override fun observeSites(kind: MediaKind?): Flow<List<String>> =
        observeVisible(kind, null, null).map { all -> all.map { it.site }.distinct() }

    override fun observeHidden(): Flow<List<LibraryItem>> =
        items.map { all -> all.filter { it.isHidden }.sortedByDescending { it.addedAt } }

    override suspend fun byId(id: Long): LibraryItem? = items.value.firstOrNull { it.id == id }

    /** Calls to [findByMediaIds] (the sheet does one per load, per chunk). */
    var findCalls = 0

    override suspend fun findByMediaIds(ids: List<String>, urls: List<String>): List<LibraryItem> {
        findCalls++
        val idSet = ids.toSet()
        val urlSet = urls.toSet()
        return items.value.filter { it.mediaId in idSet || it.sourceUrl in urlSet }
    }

    override suspend fun insert(item: LibraryItem): Long {
        val id = nextId++
        items.value = items.value + item.copy(id = id)
        return id
    }

    override suspend fun update(item: LibraryItem) {
        items.value = items.value.map { if (it.id == item.id) item else it }
    }

    override suspend fun fillInImport(
        id: Long,
        contentUri: String,
        placeholderSite: String,
        sourceUrl: String,
        site: String,
        uploader: String?,
        durationSec: Int?,
        thumbnailUri: String?,
    ): Int {
        var changed = 0
        items.value = items.value.map {
            val match = it.id == id && !it.isHidden && it.contentUri == contentUri &&
                (it.site == placeholderSite || it.thumbnailUri.isNullOrEmpty())
            if (!match) return@map it
            changed++
            it.copy(
                sourceUrl = sourceUrl.ifEmpty { it.sourceUrl },
                site = if (site == placeholderSite) it.site else site,
                uploader = it.uploader ?: uploader,
                durationSec = it.durationSec ?: durationSec,
                thumbnailUri = if (it.thumbnailUri.isNullOrEmpty()) thumbnailUri else it.thumbnailUri,
            )
        }
        return changed
    }

    override suspend fun setHidden(id: Long, hidden: Boolean) {
        items.value = items.value.map { if (it.id == id) it.copy(isHidden = hidden) else it }
    }

    override suspend fun delete(id: Long) {
        items.value = items.value.filterNot { it.id == id }
    }

    override fun observeTotalSize(kind: MediaKind): Flow<Long> =
        items.map { all -> all.filter { it.kind == kind }.sumOf { it.sizeBytes } }

    override suspend fun setResume(id: Long, positionMs: Long) {
        items.value = items.value.map { if (it.id == id) it.copy(resumePositionMs = positionMs) else it }
    }
}

fun libraryItem(
    id: Long,
    site: String,
    kind: MediaKind = MediaKind.Video,
    title: String = "Item $id",
    sizeBytes: Long = 1024L * 1024 * 100,
    addedAt: Long = id,
    resumeMs: Long = 0,
    hidden: Boolean = false,
) = LibraryItem(
    id = id,
    sourceUrl = "https://$site/$id",
    mediaId = "m$id",
    title = title,
    uploader = null,
    site = site,
    kind = kind,
    contentUri = "content://media/external/video/media/$id",
    thumbnailUri = null,
    durationSec = 125,
    sizeBytes = sizeBytes,
    formatLabel = "1080p",
    addedAt = addedAt,
    isHidden = hidden,
    resumePositionMs = resumeMs,
)
