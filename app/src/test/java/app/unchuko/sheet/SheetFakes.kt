package app.unchuko.sheet

import app.unchuko.data.dao.PresetDao
import app.unchuko.data.entities.SitePreset
import app.unchuko.download.Enqueuer
import app.unchuko.engine.DownloadRequest
import app.unchuko.engine.model.AudioFormat
import app.unchuko.engine.model.MediaInfo
import app.unchuko.engine.model.PlaylistEntry
import app.unchuko.engine.model.VideoFormat

class InMemoryPresetDao : PresetDao {
    val rows = mutableMapOf<String, SitePreset>()
    override suspend fun get(site: String): SitePreset? = rows[site]
    override suspend fun upsert(preset: SitePreset) {
        rows[preset.site] = preset
    }
    override fun observeAll(): kotlinx.coroutines.flow.Flow<List<SitePreset>> =
        kotlinx.coroutines.flow.flowOf(rows.values.sortedByDescending { it.updatedAt })
    override suspend fun delete(site: String) {
        rows.remove(site)
    }
}

class RecordingEnqueuer : Enqueuer {
    val calls = mutableListOf<Pair<MediaInfo, DownloadRequest>>()
    override suspend fun enqueue(info: MediaInfo, request: DownloadRequest): Long {
        calls += info to request
        return calls.size.toLong()
    }
}

const val MIB = 1024L * 1024
const val GIB = 1024L * MIB

fun video(id: String, height: Int, size: Long?) = VideoFormat(
    formatId = id, height = height, fps = 30, codec = "H.264", ext = "mp4", hdr = false,
    sizeBytes = size, sizeIsEstimate = false, hasAudio = false,
)

/** 12:04 YouTube video. 1080p + MP3 (320 kbps × 724 s = 28,960,000 B) = exactly 324 MiB. */
fun sampleInfo(url: String = "https://youtu.be/abc") = MediaInfo(
    url = url,
    id = "abc",
    title = "How the Universe Works",
    uploader = "Kurzgesagt",
    site = "YouTube",
    durationSec = 724,
    thumbnailUrl = null,
    videoFormats = listOf(
        video("313", 2160, 900 * MIB),
        video("137", 1080, 339_738_624L - 28_960_000L),
        video("136", 720, 150 * MIB),
    ),
    audioFormats = listOf(
        AudioFormat("251", 160, "Opus", "webm", 14 * MIB, false),
        AudioFormat("140", 129, "AAC", "m4a", 11 * MIB, false),
    ),
    subtitleLangs = listOf("en", "de"),
)

fun playlistInfo(url: String, count: Int) = MediaInfo(
    url = url,
    id = "PL1",
    title = "Big playlist",
    uploader = "Someone",
    site = "YouTube",
    durationSec = null,
    thumbnailUrl = null,
    videoFormats = emptyList(),
    audioFormats = emptyList(),
    subtitleLangs = emptyList(),
    isPlaylist = true,
    entries = (1..count).map { PlaylistEntry("https://www.youtube.com/watch?v=v$it", "Video $it", 60 * (it % 20)) },
)
