package app.unchuko.library

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import app.unchuko.data.dao.LibraryDao
import app.unchuko.data.entities.LibraryItem
import app.unchuko.data.entities.MediaKind
import app.unchuko.engine.siteKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import java.io.File
import java.io.FileOutputStream

/** A media file found in the picked folder tree. */
data class FoundFile(
    val uri: String,
    val name: String,
    val mime: String?,
    val sizeBytes: Long,
    val lastModified: Long,
    /** Folder path inside the picked tree ("" = top), to pair a file with its sidecar. */
    val dir: String = "",
)

/** The fields we use from a yt-dlp `.info.json` sidecar. */
data class SidecarInfo(
    val title: String?,
    val uploader: String?,
    val webpageUrl: String?,
    val id: String?,
    val durationSec: Int?,
    val thumbnail: String?,
    val height: Int?,
)

/** Facts read from the file itself (MediaMetadataRetriever); all optional. */
data class Probe(val durationSec: Int? = null, val title: String? = null, val artist: String? = null, val height: Int? = null)

/** Pure rules for importing earlier downloads (unit-tested). */
object ImportRules {
    private val VIDEO_EXT = setOf("mp4", "webm", "mkv", "mov", "ts", "m2ts", "flv", "3gp", "avi")
    private val AUDIO_EXT = setOf("m4a", "mp3", "ogg", "opus", "mka", "aac", "flac", "wav")
    private val idSuffix = Regex("""\s*\[([^\[\]]+)]$""")
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun extension(name: String): String = name.substringAfterLast('.', "").lowercase()

    /** A video or audio MIME type, else by extension; null = not media (sidecars, images, partial files). */
    fun kindOf(mime: String?, name: String): MediaKind? {
        val m = mime?.lowercase().orEmpty()
        return when {
            m.startsWith("video/") -> MediaKind.Video
            m.startsWith("audio/") -> MediaKind.Audio
            extension(name) in VIDEO_EXT -> MediaKind.Video
            extension(name) in AUDIO_EXT -> MediaKind.Audio
            else -> null
        }
    }

    private fun base(name: String): String = if ('.' in name) name.substringBeforeLast('.') else name

    /** "Some Title [dQw4w9WgXcQ].mp4" -> "Some Title" (yt-dlp template `%(title)s [%(id)s].%(ext)s"). */
    fun titleFromFileName(name: String): String {
        val b = base(name)
        return b.replace(idSuffix, "").trim().ifEmpty { b.trim() }
    }

    /** "Some Title [dQw4w9WgXcQ].mp4" -> "dQw4w9WgXcQ"; null without the `[id]` suffix. */
    fun mediaIdFromFileName(name: String): String? = idSuffix.find(base(name))?.groupValues?.get(1)

    /** yt-dlp names the sidecar after the media file: "<base>.info.json". */
    fun sidecarNameFor(name: String): String = base(name) + ".info.json"

    /** Library identity across reinstalls: media id (or file name) + exact size. */
    fun dedupeKey(mediaId: String, sizeBytes: Long): String = "$mediaId|$sizeBytes"

    fun isDuplicate(file: FoundFile, existingKeys: Set<String>, existingUris: Set<String>): Boolean =
        file.uri in existingUris || dedupeKey(mediaIdFromFileName(file.name) ?: file.name, file.sizeBytes) in existingKeys

    fun existingKeys(items: List<LibraryItem>): Set<String> = items.mapTo(HashSet()) { dedupeKey(it.mediaId, it.sizeBytes) }

    /** The library row [file] already is: same document first, else same dedupe key; null when it's new. */
    fun findExisting(file: FoundFile, byUri: Map<String, LibraryItem>, byKey: Map<String, LibraryItem>): LibraryItem? =
        byUri[file.uri] ?: byKey[dedupeKey(mediaIdFromFileName(file.name) ?: file.name, file.sizeBytes)]

    /**
     * An earlier import that a re-import should fill in: still labelled [IMPORTED_SITE], or the very same
     * document with no thumbnail. In-app downloads always have a real site and a MediaStore uri (never the
     * picked document's), so they are never touched; neither are rows that already have a site and thumbnail.
     * Hidden rows are left alone: hiding moved their file out of the folder, so a match is only a public duplicate.
     */
    fun needsEnrichment(row: LibraryItem, file: FoundFile): Boolean = !row.isHidden &&
        (row.site == IMPORTED_SITE || (row.thumbnailUri.isNullOrBlank() && row.contentUri == file.uri))

    /**
     * [row] with what a fresh read of its file ([fresh], from [toLibraryItem]) adds: source URL, site, and only
     * the uploader / duration / thumbnail it lacks. Id, document, identity, added date, position and hidden stay.
     */
    fun enriched(row: LibraryItem, fresh: LibraryItem): LibraryItem = row.copy(
        sourceUrl = fresh.sourceUrl.ifEmpty { row.sourceUrl },
        site = if (fresh.site != IMPORTED_SITE) fresh.site else row.site,
        uploader = row.uploader ?: fresh.uploader,
        durationSec = row.durationSec ?: fresh.durationSec,
        thumbnailUri = row.thumbnailUri?.takeIf { it.isNotBlank() } ?: fresh.thumbnailUri,
    )

    fun parseSidecar(text: String): SidecarInfo? = try {
        val o = json.parseToJsonElement(text).jsonObject
        SidecarInfo(
            title = o.str("title") ?: o.str("fulltitle"),
            uploader = o.str("uploader") ?: o.str("channel") ?: o.str("artist"),
            webpageUrl = o.str("webpage_url") ?: o.str("original_url"),
            id = o.str("id"),
            durationSec = (o["duration"] as? JsonPrimitive)?.doubleOrNull?.toInt(),
            thumbnail = o.str("thumbnail")?.takeIf { it.startsWith("https://") },
            height = (o["height"] as? JsonPrimitive)?.doubleOrNull?.toInt(),
        )
    } catch (_: Exception) {
        null
    }

    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }
        ?.contentOrNull?.takeIf { it.isNotBlank() }

    fun formatLabel(name: String, height: Int?): String {
        val ext = extension(name).uppercase().ifEmpty { "FILE" }
        return if (height != null && height > 0) "${height}p · $ext" else ext
    }

    /**
     * Sidecar first, then embedded tags, then the file name. Null when [file] isn't media.
     * [thumbnail] is chosen by the caller (see [ImportThumbs.choose]); [tags] are the embedded source URL / genre.
     */
    fun toLibraryItem(
        file: FoundFile,
        sidecar: SidecarInfo?,
        probe: Probe?,
        thumbnail: String? = sidecar?.thumbnail,
        tags: EmbeddedTags? = null,
    ): LibraryItem? {
        val kind = kindOf(file.mime, file.name) ?: return null
        val sourceUrl = sidecar?.webpageUrl ?: tags?.sourceUrl.orEmpty()
        return LibraryItem(
            sourceUrl = sourceUrl,
            mediaId = sidecar?.id ?: mediaIdFromFileName(file.name) ?: file.name,
            title = sidecar?.title ?: probe?.title?.takeIf { it.isNotBlank() } ?: titleFromFileName(file.name),
            uploader = sidecar?.uploader ?: probe?.artist?.takeIf { it.isNotBlank() },
            site = siteFor(sourceUrl, kind, tags?.genre),
            kind = kind,
            contentUri = file.uri,
            thumbnailUri = thumbnail,
            durationSec = sidecar?.durationSec ?: probe?.durationSec,
            sizeBytes = file.sizeBytes,
            formatLabel = formatLabel(file.name, if (kind == MediaKind.Video) sidecar?.height ?: probe?.height else null),
            addedAt = file.lastModified.takeIf { it > 0 } ?: System.currentTimeMillis(),
        )
    }

    const val IMPORTED_SITE = "imported"

    /**
     * The same site key an in-app download gets ([siteKey] of the URL), "imported" without a URL.
     * yt-dlp embeds `webpage_url`, which is www.youtube.com even for YouTube Music links, so an audio file
     * from youtube.com whose embedded genre is "Music" is filed under music.youtube.com (YouTube Music).
     */
    fun siteFor(sourceUrl: String, kind: MediaKind, genre: String?): String {
        if (sourceUrl.isEmpty()) return IMPORTED_SITE
        val key = siteKey(sourceUrl)
        val music = key == "youtube.com" && kind == MediaKind.Audio && genre.equals("Music", ignoreCase = true)
        return if (music) "music.youtube.com" else key
    }

    private val ytId = Regex("^[A-Za-z0-9_-]{11}$")

    /** The 11-char video id of a YouTube / YouTube Music / youtu.be URL; null otherwise. */
    fun youtubeId(url: String): String? {
        val uri = try {
            java.net.URI(url)
        } catch (_: Exception) {
            return null
        }
        val host = siteKey(url)
        if (host != "youtube.com" && host != "music.youtube.com" && host != "youtube-nocookie.com") return null
        val path = uri.rawPath.orEmpty().trim('/').split('/')
        val candidate = when {
            uri.host.orEmpty().lowercase().endsWith("youtu.be") -> path.firstOrNull()
            path.firstOrNull() == "watch" -> uri.rawQuery.orEmpty().split('&')
                .firstOrNull { it.startsWith("v=") }?.removePrefix("v=")
            path.size >= 2 && path[0] in setOf("shorts", "live", "embed", "v") -> path[1]
            else -> null
        }
        return candidate?.takeIf { ytId.matches(it) && it != "videoseries" } // /embed/videoseries is a playlist
    }

    /** `https://i.ytimg.com/vi/<id>/hqdefault.jpg` for a YouTube URL; null for other sites. */
    fun youtubeThumbnail(url: String?): String? =
        url?.let(::youtubeId)?.let { "https://i.ytimg.com/vi/$it/hqdefault.jpg" }

    /** After picking Movies/Unchuko suggest Music/Unchuko, and the other way round. */
    fun otherFolderHint(treeDocId: String): String? {
        val path = treeDocId.substringAfter(':').trimEnd('/')
        return when {
            path.equals("Movies/Unchuko", ignoreCase = true) -> "Also import Music/Unchuko"
            path.equals("Music/Unchuko", ignoreCase = true) -> "Also import Movies/Unchuko"
            else -> null
        }
    }

    /** The kind whose folder [otherFolderHint] suggests: Music/Unchuko (audio) after Movies/Unchuko, and back. */
    fun otherFolderKind(treeDocId: String): MediaKind? {
        val path = treeDocId.substringAfter(':').trimEnd('/')
        return when {
            path.equals("Movies/Unchuko", ignoreCase = true) -> MediaKind.Audio
            path.equals("Music/Unchuko", ignoreCase = true) -> MediaKind.Video
            else -> null
        }
    }

    private val langPattern = Regex("^[A-Za-z0-9_-]{1,32}$")

    /** "Clip [id].en.vtt" next to "Clip [id].mp4" -> "en"; null when it isn't that media's subtitle. */
    fun subtitleLang(mediaName: String, vttName: String): String? {
        val prefix = base(mediaName) + "."
        if (!vttName.startsWith(prefix) || !vttName.endsWith(".vtt", ignoreCase = true)) return null
        return vttName.substring(prefix.length, vttName.length - 4).takeIf { langPattern.matches(it) }
    }
}

sealed interface ImportState {
    data object Idle : ImportState
    data class Scanning(val found: Int) : ImportState
    /** [done] files of [total] checked so far, [imported] of them new and [updated] filled in. */
    data class Importing(val done: Int, val total: Int, val imported: Int = 0, val updated: Int = 0) : ImportState
    data class Finished(
        val imported: Int,
        val alreadyThere: Int,
        val failed: Int,
        /** "Also import Music/Unchuko" after a Movies pick (and vice versa); null otherwise. */
        val hint: String? = null,
        /** Earlier imports filled in with a site / thumbnail they were missing. */
        val updated: Int = 0,
        /** The folder [hint] suggests, so the hint can open the picker there; null without a hint. */
        val next: MediaKind? = null,
    ) : ImportState
    /** The folder couldn't be opened or listed (e.g. the grant was refused). */
    data object Failed : ImportState

    /** "Checked 12 of 40 · Imported 3" while running; final summary after. */
    val label: String?
        get() = if (this is Finished && hint != null) "$summary. $hint" else summary

    /** [label] without the "Also import …" hint (shown as its own action). */
    val summary: String?
        get() = when (this) {
            Idle -> null
            is Scanning -> "Looking for files… $found found"
            is Importing -> buildString {
                append("Checked $done of $total")
                if (imported > 0) append(" · Imported $imported")
                if (updated > 0) append(" · Updated $updated")
            }
            is Finished -> buildString {
                when {
                    imported == 0 && updated > 0 -> append(if (updated == 1) "Updated 1 item" else "Updated $updated items")
                    else -> {
                        append(if (imported == 1) "Imported 1 item" else "Imported $imported items")
                        if (updated > 0) append(" · Updated $updated")
                    }
                }
                if (alreadyThere > 0) append(" · $alreadyThere already in Library")
                if (failed > 0) append(" · $failed couldn't be read")
            }
            Failed -> "Couldn't read this folder"

        }
}

/**
 * Imports earlier downloads from a folder the user picks (ACTION_OPEN_DOCUMENT_TREE, no media permission).
 * Runs on Dispatchers.IO in its own scope so leaving the screen doesn't stop it.
 */
class LibraryImporter(
    private val context: Context,
    private val dao: LibraryDao,
    private val subtitleStore: app.unchuko.download.SubtitleStore? = null,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) {
    private val _state = MutableStateFlow<ImportState>(ImportState.Idle)
    val state: StateFlow<ImportState> = _state.asStateFlow()

    /** True while the Library has no visible items of [kind] (the Videos or Music segment is empty). */
    fun libraryEmpty(kind: MediaKind): Flow<Boolean> = dao.observeVisible(kind, null, null).map { it.isEmpty() }

    private val prefs get() = context.getSharedPreferences("unchuko_prefs", Context.MODE_PRIVATE)
    private val _dismissedBanners =
        MutableStateFlow<Set<MediaKind>>(MediaKind.entries.filter { prefs.getBoolean(prefKey(it), false) }.toSet())

    /** The segments whose import banner was dismissed ("Not now") or used to start an import. */
    val dismissedBanners: StateFlow<Set<MediaKind>> = _dismissedBanners.asStateFlow()

    fun bannerDismissed(kind: MediaKind): Boolean = kind in _dismissedBanners.value

    fun dismissBanner(kind: MediaKind) {
        prefs.edit().putBoolean(prefKey(kind), true).apply()
        _dismissedBanners.value = _dismissedBanners.value + kind
    }

    /** Imports [tree], picked from the picker opened at [kind]'s folder; that segment's banner is then done. */
    fun start(tree: Uri, kind: MediaKind = MediaKind.Video) {
        val s = _state.value
        if (s is ImportState.Scanning || s is ImportState.Importing) return
        _state.value = ImportState.Scanning(0)
        dismissBanner(kind)
        scope.launch {
            _state.value = try {
                run(tree)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                ImportState.Failed
            }
        }
    }

    /** Clears the summary / error line (✕ next to it). */
    fun dismiss() {
        val s = _state.value
        if (s is ImportState.Finished || s is ImportState.Failed) _state.value = ImportState.Idle
    }

    @androidx.annotation.VisibleForTesting
    internal fun showState(s: ImportState) {
        _state.value = s
    }

    private suspend fun run(tree: Uri): ImportState.Finished {
        val resolver = context.contentResolver
        resolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        // Write too when granted, so "Delete" in Library can remove an imported file.
        runCatching { resolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }

        val media = mutableListOf<FoundFile>()
        val sidecars = HashMap<String, String>() // "<dir>/<name>" -> document uri
        val images = HashMap<String, String>() // ImportThumbs.imageKey -> document uri
        val subtitles = HashMap<String, MutableList<FoundFile>>() // dir -> .vtt files
        val treeDocId = DocumentsContract.getTreeDocumentId(tree)
        walk(tree, treeDocId, "") { f ->
            when {
                f.name.endsWith(".info.json", ignoreCase = true) -> sidecars["${f.dir}/${f.name}"] = f.uri
                f.name.endsWith(".vtt", ignoreCase = true) -> subtitles.getOrPut(f.dir) { mutableListOf() } += f
                f.name.endsWith(".part", ignoreCase = true) -> Unit
                ImportThumbs.isImage(f.name) -> images[ImportThumbs.imageKey(f.dir, f.name)] = f.uri
                ImportRules.kindOf(f.mime, f.name) != null -> {
                    media += f
                    _state.value = ImportState.Scanning(media.size)
                }
            }
        }

        val index = ImportIndex(dao.observeHidden().first() + dao.observeVisible(null, null, null).first())
        val writer = ImportWriter(dao, ::dropPoster)
        val tally = ImportTally()
        val tagReader = RunTagReader { readEmbeddedTags(context, Uri.parse(it)) }
        media.forEachIndexed { i, f ->
            tally.add(importOne(f, sidecars, images, subtitles, index, writer, tagReader))
            _state.value = tally.progress(i + 1, media.size)
        }
        return tally.finished(ImportRules.otherFolderHint(treeDocId), ImportRules.otherFolderKind(treeDocId))
    }

    private suspend fun importOne(
        f: FoundFile,
        sidecars: Map<String, String>,
        images: Map<String, String>,
        subtitles: Map<String, List<FoundFile>>,
        index: ImportIndex,
        writer: ImportWriter,
        tagReader: RunTagReader,
    ): ImportOutcome {
        val match = index.match(f)
        if (match == ImportMatch.Already) return ImportOutcome.Already
        val row = (match as? ImportMatch.Enrich)?.row
        // An earlier import keeps the thumbnail it has; only a missing one is looked for (no poster churn).
        val wantThumb = row == null || row.thumbnailUri.isNullOrBlank()
        val sidecar = sidecars["${f.dir}/${ImportRules.sidecarNameFor(f.name)}"]
            ?.let { readSmallText(Uri.parse(it)) }
            ?.let(ImportRules::parseSidecar)
        val sibling = ImportThumbs.siblingImage(f.dir, f.name, images)
        val uri = Uri.parse(f.uri)
        // Our own downloads carry the source page URL in the file's tags (yt-dlp --embed-metadata).
        val tags = if (sidecar?.webpageUrl == null) tagReader.tagsFor(f.name, f.uri) else null
        val derived = ImportRules.youtubeThumbnail(sidecar?.webpageUrl ?: tags?.sourceUrl)
        val audio = ImportRules.kindOf(f.mime, f.name) == MediaKind.Audio
        var madePoster: String? = null // only a poster made in this run may be deleted again
        val item = withRetriever(uri) { r ->
            val probe = r?.let(::probe)
            val thumbnail = if (!wantThumb) null else ImportThumbs.choose(sidecar?.thumbnail, sibling, derived, audio) {
                ImportThumbs.existingPoster(ImportThumbs.thumbsDir(context.filesDir), f.uri)
                    ?: r?.let { makePoster(it, f.uri, coverOnly = audio) }?.also { madePoster = it }
            }
            ImportRules.toLibraryItem(f, sidecar, probe, thumbnail, tags)
        }
        if (row != null) return writer.enrich(row, item, madePoster, index)
        if (item == null) return ImportOutcome.Failed
        val id = writer.insert(item, madePoster, index) ?: return ImportOutcome.Failed
        // Sibling "<base>.<lang>.vtt" files become the item's subtitles (cheap: only when present).
        subtitles[f.dir].orEmpty().forEach { vtt ->
            val lang = ImportRules.subtitleLang(f.name, vtt.name) ?: return@forEach
            readSmallText(Uri.parse(vtt.uri))?.let { text -> runCatching { subtitleStore?.importVtt(id, lang, text) } }
        }
        return ImportOutcome.Imported
    }

    private fun walk(tree: Uri, docId: String, dir: String, onFile: (FoundFile) -> Unit) {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId)
        val cols = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        )
        val subdirs = mutableListOf<Pair<String, String>>()
        val cursor = context.contentResolver.query(children, cols, null, null, null)
        // The picked folder itself must be listable; an unreadable subfolder is just skipped.
        if (cursor == null && dir.isEmpty()) throw java.io.IOException("Can't list the picked folder")
        cursor?.use { c ->
            while (c.moveToNext()) {
                val id = c.getString(0) ?: continue
                val name = c.getString(1) ?: continue
                val mime = c.getString(2)
                if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                    if (!name.startsWith(".")) subdirs += id to "$dir/$name"
                    continue
                }
                val uri = DocumentsContract.buildDocumentUriUsingTree(tree, id).toString()
                val size = if (c.isNull(3)) 0L else c.getLong(3)
                val modified = if (c.isNull(4)) 0L else c.getLong(4)
                onFile(FoundFile(uri, name, mime, size, modified, dir))
            }
        }
        subdirs.forEach { (id, path) -> walk(tree, id, path, onFile) }
    }

    private fun readSmallText(uri: Uri): String? = try {
        context.contentResolver.openInputStream(uri)?.use { input ->
            val bytes = input.readNBytesCompat(MAX_SIDECAR_BYTES + 1)
            if (bytes.size > MAX_SIDECAR_BYTES) null else bytes.decodeToString()
        }
    } catch (_: Exception) {
        null
    }

    private fun java.io.InputStream.readNBytesCompat(limit: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        while (out.size() < limit) {
            val n = read(buf, 0, minOf(buf.size, limit - out.size()))
            if (n < 0) break
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    /** Runs [block] with the file opened in a MediaMetadataRetriever, or with null when it can't be opened. */
    private fun <T> withRetriever(uri: Uri, block: (MediaMetadataRetriever?) -> T): T {
        val r = MediaMetadataRetriever()
        return try {
            val opened = try {
                r.setDataSource(context, uri)
                true
            } catch (_: Exception) {
                false
            }
            block(if (opened) r else null)
        } finally {
            runCatching { r.release() }
        }
    }

    private fun probe(r: MediaMetadataRetriever): Probe? = try {
        Probe(
            durationSec = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?.let { (it / 1000).toInt() },
            title = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE),
            artist = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST),
            height = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull(),
        )
    } catch (_: Exception) {
        null
    }

    /**
     * A local poster in filesDir/thumbs/<sha1 of the document uri>.jpg: the embedded cover (audio), else a
     * frame near the start. Best effort: null on any failure, the import goes on without a thumbnail.
     */
    private fun makePoster(r: MediaMetadataRetriever, documentUri: String, coverOnly: Boolean = false): String? {
        var tmp: File? = null
        return try {
            val cover = r.embeddedPicture?.let(::decodeCover)
            val bitmap = cover ?: (if (coverOnly) null else frame(r)) ?: return null
            val dir = ImportThumbs.thumbsDir(context.filesDir).apply { mkdirs() }
            val target = File(dir, ImportThumbs.posterFileName(documentUri))
            val partial = File(dir, target.name + ".tmp").also { tmp = it }
            try {
                FileOutputStream(partial).use { out ->
                    if (!bitmap.compress(Bitmap.CompressFormat.JPEG, ImportThumbs.JPEG_QUALITY, out)) return null
                }
            } finally {
                bitmap.recycle()
            }
            if (!partial.renameTo(target)) return null
            ImportThumbs.posterUri(target)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        } finally {
            tmp?.takeIf { it.exists() }?.delete()
        }
    }

    private fun decodeCover(bytes: ByteArray): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val opts = BitmapFactory.Options().apply { inSampleSize = ImportThumbs.sampleSize(bounds.outWidth, bounds.outHeight) }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    }

    private fun frame(r: MediaMetadataRetriever): Bitmap? {
        val durationMs = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
        val timeUs = ImportThumbs.frameTimeUs(durationMs)
        val option = MediaMetadataRetriever.OPTION_CLOSEST_SYNC
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            return r.getScaledFrameAtTime(timeUs, option, ImportThumbs.MAX_W, ImportThumbs.MAX_H)
        }
        val full = r.getFrameAtTime(timeUs, option) ?: return null
        val (w, h) = ImportThumbs.fitWithin(full.width, full.height)
        if (w == full.width && h == full.height) return full
        return Bitmap.createScaledBitmap(full, w, h, true).also { if (it !== full) full.recycle() }
    }

    /** Removes a poster made for an item that didn't make it into the library. */
    private fun dropPoster(thumbnailUri: String?) {
        runCatching { ImportThumbs.ownedPoster(thumbnailUri, ImportThumbs.thumbsDir(context.filesDir))?.delete() }
    }

    companion object {
        /**
         * Before 1.1.2 one flag covered every segment; it is kept as the Videos flag, so whoever dismissed or used
         * the banner then still never sees the Videos one again but gets the Music one once.
         */
        private const val PREF_BANNER_VIDEO = "import_banner_dismissed"
        private const val PREF_BANNER_AUDIO = "import_banner_dismissed_music"
        private const val MAX_SIDECAR_BYTES = 4 shl 20

        private fun prefKey(kind: MediaKind) = when (kind) {
            MediaKind.Video -> PREF_BANNER_VIDEO
            MediaKind.Audio -> PREF_BANNER_AUDIO
        }

        /** Picker starts in Movies/Unchuko for videos, Music/Unchuko for music. */
        fun initialUri(kind: MediaKind = MediaKind.Video): Uri = DocumentsContract.buildDocumentUri(
            "com.android.externalstorage.documents",
            if (kind == MediaKind.Audio) "primary:Music/Unchuko" else "primary:Movies/Unchuko",
        )
    }
}
