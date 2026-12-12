package app.unchuko.sheet

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.unchuko.data.vault.CookieVault
import app.unchuko.data.entities.MediaKind
import app.unchuko.download.Enqueuer
import app.unchuko.download.LibraryMapping
import app.unchuko.library.selection.countNoun
import app.unchuko.download.ErrorCopy
import app.unchuko.engine.DeviceVideoCap
import app.unchuko.engine.DownloadErrorKind
import app.unchuko.engine.DownloadRequest
import app.unchuko.engine.DrmHosts
import app.unchuko.engine.EngineFailure
import app.unchuko.engine.ErrorDetail
import app.unchuko.engine.MediaEngine
import app.unchuko.engine.Selection
import app.unchuko.engine.TrimRange
import app.unchuko.engine.extractFirstUrl
import app.unchuko.engine.formatSize
import app.unchuko.engine.isMusicSite
import app.unchuko.engine.model.MediaInfo
import app.unchuko.engine.model.PlaylistEntry
import app.unchuko.engine.model.VideoFormat
import app.unchuko.engine.siteDisplayName
import app.unchuko.engine.siteKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

/**
 * Runs a fetch with the site's cookies (plain-text temp file only for the length of the call), if any.
 * Does blocking file/crypto work: call it off the main thread.
 */
class CookieSource(private val vault: CookieVault, private val tmpDir: File) {
    suspend fun <T> withCookiesFor(key: String, block: suspend (cookiesPath: String?) -> T): T {
        val domain = app.unchuko.engine.cookieDomainFor(key, vault.domains()) ?: return block(null)
        return vault.withCookiesFile(setOf(domain), tmpDir) { block(it.path) }
    }
}

class FormatSheetViewModel(
    private val engine: MediaEngine,
    private val presets: PresetResolver,
    private val queue: Enqueuer,
    private val freeSpace: () -> Long,
    private val cookies: CookieSource? = null,
    private val defaultSubtitleLang: suspend () -> String? = { null },
    private val updateEngine: suspend () -> Unit = {},
    /** Cold start: the app's background engine init may still be running; fetch waits for it. */
    private val engineInit: app.unchuko.download.EngineInitializer? = null,
    /** Vault decryption + temp cookie file + fetch run here (never on the main thread). */
    private val io: CoroutineDispatcher = Dispatchers.IO,
    /** Can this phone decode the format? Unplayable rows stay downloadable but lose "Best"/presets. */
    private val canPlay: (VideoFormat) -> Boolean = { true },
    /** Device decode limits for playlist "Best" (null = uncapped). Blocking: called on [io]. */
    private val videoCap: () -> DeviceVideoCap? = { null },
    /** "Already in your library" lookup (null = none, e.g. tests that don't care). Called on [io]. */
    private val matcher: LibraryMatcher? = null,
    /** The library check never holds the playlist's Download longer than this; then nothing is marked. */
    private val libraryCheckTimeoutMs: Long = 1_500,
) : ViewModel() {
    private val _state = MutableStateFlow(SheetState())
    val state: StateFlow<SheetState> = _state.asStateFlow()

    private var loadedText: String? = null
    private var url: String? = null
    private var fetchJob: Job? = null

    /** True when this sheet was reopened right after signing in for its link ([load]). */
    private var afterSignIn = false

    /**
     * Pulls the first URL out of [sharedText] and fetches its formats. Repeated calls with the same text are no-ops.
     * [afterSignIn]: the sheet follows a sign-in for this link, so a NeedsLogin failure says the sign-in didn't
     * give access ([ErrorCopy.STILL_NEEDS_SIGN_IN]) instead of asking again as if nothing happened. Nothing here
     * opens sign-in by itself: that stays the user's tap, so there is no redirect loop.
     */
    fun load(sharedText: String, afterSignIn: Boolean = false) {
        if (sharedText == loadedText) return
        loadedText = sharedText
        this.afterSignIn = afterSignIn
        startFetch()
    }

    /** Re-fetches the current link ("Try again"). */
    fun retry() = startFetch()

    /** "Update & retry" for ExtractorOutdated: updates yt-dlp, then re-fetches. */
    fun updateAndRetry() {
        fetchJob?.cancel()
        _state.update { it.copy(loading = true, error = null, errorDetail = null) }
        fetchJob = viewModelScope.launch {
            try {
                updateEngine()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Update failed: the re-fetch below still reports the real state.
            }
            fetch()
        }
    }

    private fun startFetch() {
        fetchJob?.cancel()
        fetchJob = viewModelScope.launch { fetch() }
    }

    private suspend fun fetch() {
        val text = loadedText ?: return
        val link = extractFirstUrl(text)
        if (link == null) {
            _state.value = SheetState(loading = false, error = DownloadErrorKind.Unsupported)
            return
        }
        url = link
        val key = siteKey(link)
        // DRM services (Spotify, Netflix…): say so at once, without running yt-dlp. A Netflix title page would
        // otherwise "succeed" with the page's background trailers.
        DrmHosts.match(link)?.let { drm ->
            runCatching { android.util.Log.i("Unchuko/Fetch", "site=$key kind=DrmProtected: known DRM host, not fetched") }
            _state.value = SheetState(loading = false, siteKey = key, siteName = drm.name, error = DownloadErrorKind.DrmProtected)
            return
        }
        val name = siteDisplayName(key)
        _state.value = SheetState(loading = true, siteKey = key, siteName = name)
        usedCookies = false
        val info = try {
            withContext(io) {
                engineInit?.ensureFetch()
                cookies?.withCookiesFor(key) { usedCookies = it != null; engine.fetchInfo(link, it) }
                    ?: engine.fetchInfo(link, null)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: EngineFailure) {
            val detail = logFetchFailure(key, e.kind, e)
            val body = if (afterSignIn && e.kind == DownloadErrorKind.NeedsLogin) ErrorCopy.STILL_NEEDS_SIGN_IN else null
            _state.update { it.copy(loading = false, error = e.kind, errorBody = body, errorDetail = detail) }
            return
        } catch (e: Exception) {
            val detail = logFetchFailure(key, DownloadErrorKind.Unknown, e)
            _state.update { it.copy(loading = false, error = DownloadErrorKind.Unknown, errorDetail = detail) }
            return
        }
        if (info.isPlaylist && info.entries.isEmpty()) {
            // e.g. a YouTube Music artist page: yt-dlp finds no tabs to list. Say why instead of "0 items".
            _state.update {
                it.copy(loading = false, error = DownloadErrorKind.NoMedia, errorBody = ErrorCopy.emptyPlaylistBody(link))
            }
            return
        }
        val chips = presets.chipsFor(key)
        val saved = presets.saved(key)
        val chip = chips.firstOrNull { it.kind == PresetChip.Kind.MyUsual } ?: chips.first()
        val wantedSubs = saved?.subtitlesLang ?: defaultSubtitleLang()
        val subs = wantedSubs?.takeIf { it in info.subtitleLangs }
        val unplayable = try {
            withContext(io) { info.videoFormats.filterNot(canPlay).map { RowKeys.video(it.formatId) }.toSet() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            emptySet()
        }
        val base = SheetState(
            loading = false,
            info = info,
            presetChips = chips,
            activeChip = chip,
            siteKey = key,
            siteName = name,
            subtitlesLang = subs,
            unplayable = unplayable,
        )
        if (info.isPlaylist) {
            // The list shows right away, everything checked; Download waits (briefly) for the library check.
            val all = PlaylistState(selected = info.entries.indices.toSet(), checkingLibrary = true)
            _state.value = derivePlaylist(base.copy(playlist = all))
            // In parallel, off the main thread: the library check (capped at [libraryCheckTimeoutMs]) and the
            // two device reads the estimate needs, read once here so toggles only redo the O(n) sum.
            val refs = info.entries.map { MediaRef(it.url, it.id) }
            val (have, maxHeight, free) = coroutineScope {
                val have = async { checkLibrary(refs, key) }
                val cap = async(io) { runCatching { videoCap() }.getOrNull()?.maxHeight }
                val free = async(io) { runCatching { freeSpace() }.getOrNull() }
                Triple(have.await(), cap.await(), free.await())
            }
            // Entries already downloaded (or downloading) go unchecked; the user can check them again.
            _state.update { s ->
                val p = s.playlist ?: return@update s
                derivePlaylist(
                    s.copy(
                        playlist = p.copy(
                            selected = p.selected - have.keys, duplicates = have, maxHeight = maxHeight,
                            freeBytes = free, checkingLibrary = false,
                        ),
                    ),
                )
            }
        } else {
            _state.value = recompute(base.copy(selected = rowsFor(chip.selection, info, playable(unplayable))))
            // A short link (vm.tiktok.com/…) is stored as shared, a later share may be canonical: check both.
            val refs = listOf(MediaRef(link, info.id)) + listOfNotNull(info.url.takeIf { it.isNotBlank() && it != link }?.let { MediaRef(it, info.id) })
            val have = checkLibrary(refs, key).values
            val note = if (AlreadyHave.Downloaded in have) AlreadyHave.Downloaded else have.firstOrNull()
            if (note != null) _state.update { it.copy(alreadyHave = note) }
        }
    }

    /**
     * Which [refs] are already in the library or being downloaded. Runs on [io] beside the sheet, never blocks
     * it: a failure, or no answer within [libraryCheckTimeoutMs], means "none" (the blocking work is left to
     * finish in the background and dropped).
     */
    private suspend fun checkLibrary(refs: List<MediaRef>, key: String): Map<Int, AlreadyHave> {
        val m = matcher ?: return emptyMap()
        val lookup = viewModelScope.async(io) { runCatching { m.match(refs, key) }.getOrNull() }
        return try {
            withTimeoutOrNull(libraryCheckTimeoutMs) { lookup.await() }.orEmpty()
        } finally {
            if (!lookup.isCompleted) lookup.cancel()
        }
    }

    fun toggle(rowKey: String) = _state.update { s ->
        val selected = if (rowKey in s.selected) s.selected - rowKey else s.selected + rowKey
        recompute(s.copy(selected = selected, activeChip = null))
    }

    fun applyPreset(chip: PresetChip) = _state.update { s ->
        val info = s.info ?: return@update s
        if (info.isPlaylist) derivePlaylist(s.copy(activeChip = chip))
        else recompute(s.copy(selected = rowsFor(chip.selection, info, playable(s.unplayable)), activeChip = chip))
    }

    /** null = full video. A range covering the whole duration is stored as null. */
    fun setTrim(t: TrimRange?) = _state.update { s ->
        val duration = s.info?.durationSec
        val normalized = t?.takeUnless { duration != null && it.startSec <= 0 && it.endSec >= duration }
        recompute(s.copy(trim = normalized))
    }

    fun setSubtitles(lang: String?) = _state.update { it.copy(subtitlesLang = lang) }

    /** Queues one task per selected row; remembers the choice as the site's preset. */
    suspend fun download(): List<Long> {
        val s = _state.value
        val info = s.info ?: return emptyList()
        val link = url ?: return emptyList()
        if (!s.canDownload || s.submitting || info.isPlaylist) return emptyList()
        val selections = orderedRows(info).filter { it in s.selected }.mapNotNull { selectionFor(it, info) }
        if (selections.isEmpty()) return emptyList()
        _state.update { it.copy(submitting = true) }
        try {
            // A stored format id can be gone by download time; the fallback then needs this phone's decoders.
            val cap = if (selections.any { it is Selection.Video }) withContext(io) { runCatching { videoCap() }.getOrNull() } else null
            val ids = selections.map { sel ->
                val selCap = if (sel is Selection.Video) cap else null
                queue.enqueue(
                    info,
                    DownloadRequest(url = link, selection = sel, subtitlesLang = s.subtitlesLang, trim = s.trim, outputDir = "", videoCap = selCap),
                )
            }
            s.siteKey?.let { presets.remember(it, s.activeChip?.selection ?: selections.first(), s.subtitlesLang) }
            return ids
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            enqueueFailed()
            return emptyList()
        } finally {
            _state.update { it.copy(submitting = false) }
        }
    }

    // --- Playlist picker ---

    fun visibleEntries(): List<IndexedValue<PlaylistEntry>> {
        val s = _state.value
        val entries = s.info?.entries ?: return emptyList()
        return entries.withIndex().filter { matches(it.value, s.playlist?.filter ?: PlaylistFilter.All) }
    }

    fun setPlaylistFilter(filter: PlaylistFilter) = _state.update { s ->
        derivePlaylist(s.copy(playlist = s.playlist?.copy(filter = filter)))
    }

    fun togglePlaylistEntry(index: Int) = _state.update { s ->
        val p = s.playlist ?: return@update s
        derivePlaylist(s.copy(playlist = p.copy(selected = if (index in p.selected) p.selected - index else p.selected + index)))
    }

    /** "Select all" over the visible entries; see [selectAllStep] for how duplicates are treated. */
    fun selectAllVisible() {
        val visible = visibleEntries().map { it.index }.toSet()
        _state.update { s ->
            val p = s.playlist ?: return@update s
            derivePlaylist(s.copy(playlist = p.copy(selected = selectAllStep(p.selected, visible, p.duplicates.keys))))
        }
    }

    /** Number of selected entries that pass the current filter ("Download N songs from …"). */
    fun playlistCount(): Int = _state.value.playlist?.count ?: 0

    /** Queues one task per selected (and visible) entry with the current preset; nothing is queued before this. */
    suspend fun confirmPlaylist(): List<Long> {
        val s = _state.value
        val info = s.info ?: return emptyList()
        val p = s.playlist ?: return emptyList()
        if (s.submitting || p.checkingLibrary) return emptyList()
        val selection = playlistSelection(s.activeChip?.selection)
        val chosen = visibleEntries().filter { it.index in p.selected }.map { it.value }
        _state.update { it.copy(submitting = true) }
        try {
            val cap = if (selection == Selection.Best) withContext(io) { runCatching { videoCap() }.getOrNull() } else null
            return chosen.map { entry ->
                // Entry's own uploader only: on user-made playlists the playlist uploader is its owner (maybe the user).
                val entryInfo = MediaInfo(
                    url = entry.url, id = entry.id, title = entry.title, uploader = entry.uploader,
                    site = info.site, durationSec = entry.durationSec, thumbnailUrl = entry.thumbnailUrl,
                    videoFormats = emptyList(), audioFormats = emptyList(), subtitleLangs = emptyList(),
                )
                queue.enqueue(entryInfo, DownloadRequest(url = entry.url, selection = selection, subtitlesLang = s.subtitlesLang, outputDir = "", videoCap = cap))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            enqueueFailed()
            return emptyList()
        } finally {
            _state.update { it.copy(submitting = false) }
        }
    }

    /** Whether the last fetch sent saved sign-in cookies (logged and shown on failure only, never the cookies). */
    @Volatile private var usedCookies = false

    /**
     * A fetch failure in logcat (site, kind, whether cookies were sent, the redacted yt-dlp error). Returns the
     * error sheet's "Technical details" text: the sign-in line, then the same redacted text.
     */
    private fun logFetchFailure(site: String, kind: DownloadErrorKind, e: Throwable): String {
        val redacted = ErrorDetail.of(e)
        runCatching {
            android.util.Log.w("Unchuko/Fetch", "site=$site kind=$kind cookies=$usedCookies: $redacted")
        }
        return fetchDetail(usedCookies, redacted)
    }

    /** Queueing threw (e.g. database or WorkManager failure): show the error sheet, keep the sheet open. */
    private fun enqueueFailed() = _state.update { it.copy(error = DownloadErrorKind.Unknown, errorBody = null, errorDetail = null) }

    // --- Derivations ---

    /**
     * Refreshes the playlist picker's derived fields after a selection, filter or preset change: O(entries),
     * once per change (never per frame), so the picker just reads them.
     */
    private fun derivePlaylist(s: SheetState): SheetState {
        val p = s.playlist ?: return s
        val entries = s.info?.entries.orEmpty()
        fun visible(i: Int) = i in entries.indices && matches(entries[i], p.filter)
        val chosen = p.selected.filter(::visible)
        val selection = playlistSelection(s.activeChip?.selection)
        val kbps = PlaylistSizeEstimate.kbpsFor(selection, p.maxHeight, isMusicSite(s.siteKey))
        val (sizeLine, warning) = if (p.checkingLibrary) CHECKING_LIBRARY to false
        else PlaylistSizeEstimate.line(PlaylistSizeEstimate.estimate(entries, chosen, kbps), chosen.size, p.freeBytes)
        return s.copy(
            playlist = p.copy(
                count = chosen.size,
                duplicatesLine = duplicatesLine(p.duplicates.filterKeys(::visible), p.selected),
                sizeLine = sizeLine,
                sizeIsWarning = warning,
                downloadLabel = playlistButton(chosen.size, playlistKind(selection, s.siteKey), s.siteName),
            ),
        )
    }

    private fun recompute(s: SheetState): SheetState {
        val info = s.info ?: return s
        val n = s.selected.size
        val summary = when (n) {
            0 -> "No items selected"
            1 -> "1 item selected"
            else -> "$n items selected"
        }
        val fraction = trimFraction(s.trim, info.durationSec)
        val sizes = s.selected.map { rowSize(it, info) }
        val known = sizes.filterNotNull()
        val needed = if (known.isEmpty()) null else (known.sum() * fraction).toLong()
        val free = freeSpace()
        val fits = needed == null || needed <= free
        val sizeLine = if (!fits) "Not enough space — needs ${formatSize(needed)}, ${formatFree(free)} free"
        else "${formatSize(needed)} · ${formatFree(free)} free"
        return s.copy(summary = summary, sizeLine = sizeLine, canDownload = n > 0 && fits)
    }

    private fun trimFraction(trim: TrimRange?, duration: Int?): Double {
        if (trim == null || duration == null || duration <= 0) return 1.0
        return ((trim.endSec - trim.startSec).toDouble() / duration).coerceIn(0.0, 1.0)
    }

    companion object {
        const val MP3_KBPS = 320

        /** The playlist action bar's detail while the library check runs (Download is held until it ends). */
        const val CHECKING_LIBRARY = "Checking library…"

        /**
         * The "Select all" rule with duplicates (entries already downloaded or downloading) among [visible]:
         * 1. every visible entry is selected → clear the visible entries;
         * 2. else every visible non-duplicate is selected → also select the visible duplicates (so a second
         *    tap re-downloads them on purpose);
         * 3. else → select the visible non-duplicates; duplicates keep whatever the user gave them.
         * Without duplicates this is the plain toggle: select all, or clear when all are selected.
         */
        fun selectAllStep(selected: Set<Int>, visible: Set<Int>, duplicates: Set<Int>): Set<Int> {
            val others = visible - duplicates
            return when {
                selected.containsAll(visible) -> selected - visible
                selected.containsAll(others) -> selected + visible
                else -> selected + others
            }
        }

        /**
         * "3 already in your library — unchecked", "2 already in your library, 1 downloading — unchecked";
         * the "— unchecked" goes once the user checks any of them again. null without duplicates.
         */
        fun duplicatesLine(duplicates: Map<Int, AlreadyHave>, selected: Set<Int>): String? {
            if (duplicates.isEmpty()) return null
            val inLibrary = duplicates.values.count { it == AlreadyHave.Downloaded }
            val downloading = duplicates.size - inLibrary
            val parts = listOfNotNull(
                inLibrary.takeIf { it > 0 }?.let { "$it already in your library" },
                downloading.takeIf { it > 0 }?.let { if (inLibrary > 0) "$it downloading" else "$it already downloading" },
            ).joinToString(", ")
            val unchecked = duplicates.keys.none { it in selected }
            return if (unchecked) "$parts — unchecked" else parts
        }

        /**
         * What a playlist's entries are, for copy: songs when the preset is audio or the site is a music site
         * ([isMusicSite]: Best there is still the audio), videos on other known sites, null (items) when unknown.
         */
        fun playlistKind(selection: Selection, siteKey: String?): MediaKind? = when {
            isMusicSite(siteKey) -> MediaKind.Audio
            siteKey.isNullOrBlank() -> null
            else -> LibraryMapping.kindOf(selection)
        }

        /** "Download 20 songs from YouTube Music", "Download 1 video from YouTube", "Download 3 items". */
        fun playlistButton(count: Int, kind: MediaKind?, siteName: String): String =
            "Download ${countNoun(count, kind)}" + if (siteName.isBlank()) "" else " from $siteName"

        /** Header note for a single link that's already covered; downloading it again is still allowed. */
        fun alreadyHaveNote(have: AlreadyHave?): String? = when (have) {
            null -> null
            AlreadyHave.Downloaded -> "Already in your library"
            AlreadyHave.Downloading -> "Already downloading"
        }

        /** "Technical details" for a failed fetch: was the saved sign-in sent, then the redacted error. */
        fun fetchDetail(sentCookies: Boolean, redacted: String): String =
            "Sent saved sign-in: ${if (sentCookies) "yes" else "no"}" + if (redacted.isBlank()) "" else "\n$redacted"

        /**
         * Ruling R15: a preset's concrete format id belongs to one video, so playlist entries only get the
         * generic form: video/best → Best, any audio → MP3 320.
         */
        fun playlistSelection(preset: Selection?): Selection = when (preset) {
            null, Selection.Best, is Selection.Video -> Selection.Best
            is Selection.Audio, is Selection.AudioMp3 -> Selection.AudioMp3(MP3_KBPS)
        }

        /** Display order of rows: videos, audios, MP3. */
        fun orderedRows(info: MediaInfo): List<String> =
            info.videoFormats.map { RowKeys.video(it.formatId) } + info.audioFormats.map { RowKeys.audio(it.formatId) } + RowKeys.MP3

        /** MP3 size estimate: 320 kbps × duration. */
        fun mp3Size(info: MediaInfo): Long? = info.durationSec?.let { it.toLong() * MP3_KBPS * 1000 / 8 }

        fun rowSize(key: String, info: MediaInfo): Long? = when {
            key == RowKeys.MP3 -> mp3Size(info)
            key.startsWith("v:") -> info.videoFormats.firstOrNull { RowKeys.video(it.formatId) == key }?.sizeBytes
            key.startsWith("a:") -> info.audioFormats.firstOrNull { RowKeys.audio(it.formatId) == key }?.sizeBytes
            else -> null
        }

        fun selectionFor(key: String, info: MediaInfo): Selection? = when {
            key == RowKeys.MP3 -> Selection.AudioMp3(MP3_KBPS)
            key.startsWith("v:") -> info.videoFormats.firstOrNull { RowKeys.video(it.formatId) == key }
                ?.let { Selection.Video(it.formatId, it.height, it.ext) }
            key.startsWith("a:") -> info.audioFormats.firstOrNull { RowKeys.audio(it.formatId) == key }
                ?.let { Selection.Audio(it.formatId, it.ext) }
            else -> null
        }

        private fun playable(unplayable: Set<String>): (VideoFormat) -> Boolean = { RowKeys.video(it.formatId) !in unplayable }

        /**
         * Maps a preset onto this video's rows (format ids differ between videos and sites). Video picks prefer
         * formats [playable] on this phone; an unplayable one is chosen only if none is playable.
         */
        fun rowsFor(selection: Selection, info: MediaInfo, playable: (VideoFormat) -> Boolean = { true }): Set<String> {
            val allVideos = info.videoFormats
            val playableVideos = allVideos.filter(playable)
            val videos = playableVideos.ifEmpty { allVideos }
            val audios = info.audioFormats
            fun bestVideo() = videos.maxWithOrNull(compareBy({ it.height }, { it.sizeBytes ?: 0L }))
            fun bestAudio() = audios.maxWithOrNull(compareBy({ it.abrKbps ?: 0 }, { it.sizeBytes ?: 0L }))
            fun best(): Set<String> = bestVideo()?.let { setOf(RowKeys.video(it.formatId)) }
                ?: bestAudio()?.let { setOf(RowKeys.audio(it.formatId)) }
                ?: setOf(RowKeys.MP3)
            return when (selection) {
                Selection.Best -> best()
                is Selection.AudioMp3 -> setOf(RowKeys.MP3)
                is Selection.Video -> {
                    val match = videos.firstOrNull { it.formatId == selection.formatId && it.height == selection.height }
                        ?: videos.firstOrNull { it.height == selection.height && it.ext == selection.ext }
                        ?: videos.firstOrNull { it.height == selection.height }
                        ?: videos.filter { it.height < selection.height }.maxByOrNull { it.height }
                    match?.let { setOf(RowKeys.video(it.formatId)) } ?: best()
                }
                is Selection.Audio -> {
                    val match = audios.firstOrNull { it.formatId == selection.formatId && it.ext == selection.ext }
                        ?: audios.filter { it.ext == selection.ext }.maxByOrNull { it.abrKbps ?: 0 }
                        ?: bestAudio()
                    match?.let { setOf(RowKeys.audio(it.formatId)) } ?: setOf(RowKeys.MP3)
                }
            }
        }

        fun matches(entry: PlaylistEntry, filter: PlaylistFilter): Boolean = when (filter) {
            PlaylistFilter.All -> true
            PlaylistFilter.Short -> entry.durationSec?.let { it < 600 } ?: false
            PlaylistFilter.Long -> entry.durationSec?.let { it >= 600 } ?: false
        }

        /** Free space without the "~": "41 GB", "3.5 GB", "100 MB". */
        fun formatFree(bytes: Long): String {
            val gib = 1024.0 * 1024 * 1024
            val mib = 1024.0 * 1024
            return when {
                bytes >= 10 * gib -> "${(bytes / gib).toLong()} GB"
                bytes >= gib -> String.format(Locale.ROOT, "%.1f GB", bytes / gib)
                else -> "${Math.round(bytes / mib)} MB"
            }
        }

        /** Seconds as m:ss (or h:mm:ss). */
        fun mss(sec: Int): String {
            val h = sec / 3600
            val m = (sec % 3600) / 60
            val s = sec % 60
            return if (h > 0) "%d:%02d:%02d".format(Locale.ROOT, h, m, s) else "%d:%02d".format(Locale.ROOT, m, s)
        }
    }
}
