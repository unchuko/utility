package app.unchuko.sheet

import app.unchuko.engine.DownloadErrorKind
import app.unchuko.engine.Selection
import app.unchuko.engine.TrimRange
import app.unchuko.engine.model.MediaInfo

/** A preset chip above the format list. [selection] is what tapping it selects. */
data class PresetChip(val label: String, val selection: Selection, val kind: Kind) {
    enum class Kind { Best, MyUsual, Mp3 }
}

enum class PlaylistFilter(val label: String) { All("All"), Short("< 10 min"), Long("> 10 min") }

data class PlaylistState(
    /** Indexes into `info.entries`. */
    val selected: Set<Int>,
    val filter: PlaylistFilter = PlaylistFilter.All,
)

data class SheetState(
    val loading: Boolean = true,
    val info: MediaInfo? = null,
    /** Row keys: "v:<formatId>", "a:<formatId>", "mp3". */
    val selected: Set<String> = emptySet(),
    val presetChips: List<PresetChip> = emptyList(),
    /** "2 items selected". */
    val summary: String = "",
    /** "~324 MB · 41 GB free" or "Not enough space — needs ~X, Y free". */
    val sizeLine: String = "",
    val canDownload: Boolean = false,
    val error: DownloadErrorKind? = null,
    /** Replaces the error sheet's default body for [error] (e.g. an empty playlist or channel). */
    val errorBody: String? = null,
    /**
     * For a failed fetch: whether saved sign-in cookies were sent, then the redacted yt-dlp/exception text
     * ([app.unchuko.engine.ErrorDetail]). Shown under "Technical details"; null otherwise.
     */
    val errorDetail: String? = null,
    val subtitlesLang: String? = null,
    val trim: TrimRange? = null,
    /** The chip whose selection is currently applied, if any. */
    val activeChip: PresetChip? = null,
    /** Site key ("youtube.com") of the loaded URL. */
    val siteKey: String? = null,
    /** Site display name ("YouTube"), for copy. */
    val siteName: String = "",
    /** Non-null when the link is a playlist; the sheet shows the playlist picker. */
    val playlist: PlaylistState? = null,
    /** True while queueing, so Download can't be tapped twice. */
    val submitting: Boolean = false,
    /** Video row keys this phone can't decode ("Won't play on this phone"); still downloadable. */
    val unplayable: Set<String> = emptySet(),
)

object RowKeys {
    const val MP3 = "mp3"
    fun video(formatId: String) = "v:$formatId"
    fun audio(formatId: String) = "a:$formatId"
}
