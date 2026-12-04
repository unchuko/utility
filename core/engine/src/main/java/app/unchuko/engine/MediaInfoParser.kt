package app.unchuko.engine

import app.unchuko.engine.model.AudioFormat
import app.unchuko.engine.model.MediaInfo
import app.unchuko.engine.model.PlaylistEntry
import app.unchuko.engine.model.VideoFormat
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlin.math.roundToLong

object MediaInfoParser {
    private val json = Json { ignoreUnknownKeys = true }

    fun parse(jsonString: String): MediaInfo {
        val root = json.parseToJsonElement(jsonString).jsonObject

        // Check if it's a playlist
        val type = root["_type"]?.jsonPrimitive?.content
        if (type == "playlist") {
            return parsePlaylist(root)
        }

        return parseVideo(root)
    }

    private fun parsePlaylist(root: Map<String, JsonElement>): MediaInfo {
        val entries = root["entries"]?.jsonArray?.map { entryElement ->
            val entry = entryElement.jsonObject
            PlaylistEntry(
                url = entry["url"]?.jsonPrimitive?.content ?: "",
                title = entry["title"]?.jsonPrimitive?.content ?: "",
                durationSec = entry["duration"]?.jsonPrimitive?.int
            )
        } ?: emptyList()

        val webpageUrl = root["webpage_url"]?.jsonPrimitive?.content ?: ""

        return MediaInfo(
            url = webpageUrl,
            id = root["id"]?.jsonPrimitive?.content ?: "",
            title = root["title"]?.jsonPrimitive?.content ?: "",
            uploader = root["uploader"]?.jsonPrimitive?.content,
            site = siteDisplayName(siteKey(webpageUrl)),
            durationSec = null,
            thumbnailUrl = null,
            videoFormats = emptyList(),
            audioFormats = emptyList(),
            subtitleLangs = emptyList(),
            isPlaylist = true,
            entries = entries
        )
    }

    private fun parseVideo(root: Map<String, JsonElement>): MediaInfo {
        val webpageUrl = root["webpage_url"]?.jsonPrimitive?.content ?: ""
        val duration = root["duration"]?.jsonPrimitive?.int

        val formats = root["formats"]?.jsonArray?.map { it.jsonObject } ?: emptyList()

        // Parse subtitle languages
        val subtitleLangs = root["subtitles"]?.jsonObject?.keys?.toList() ?: emptyList()

        // Separate audio and video formats
        val (audioFormats, videoFormatsRaw) = separateFormats(formats, duration)

        // Select one video format per height
        val videoFormats = selectVideoFormats(videoFormatsRaw, audioFormats)

        return MediaInfo(
            url = webpageUrl,
            id = root["id"]?.jsonPrimitive?.content ?: "",
            title = root["title"]?.jsonPrimitive?.content ?: "",
            uploader = root["uploader"]?.jsonPrimitive?.content,
            site = siteDisplayName(siteKey(webpageUrl)),
            durationSec = duration,
            thumbnailUrl = root["thumbnail"]?.jsonPrimitive?.content,
            videoFormats = videoFormats.sortedByDescending { it.height },
            audioFormats = audioFormats,
            subtitleLangs = subtitleLangs
        )
    }

    private fun separateFormats(
        formats: List<Map<String, JsonElement>>,
        duration: Int?
    ): Pair<List<AudioFormat>, List<ParsedVideoFormat>> {
        val audioFormats = mutableListOf<AudioFormat>()
        val videoFormats = mutableListOf<ParsedVideoFormat>()

        for (format in formats) {
            val vcodec = format["vcodec"]?.jsonPrimitive?.content ?: "none"
            val acodec = format["acodec"]?.jsonPrimitive?.content ?: "none"
            val ext = format["ext"]?.jsonPrimitive?.content ?: ""

            // Skip storyboards
            if (ext == "mhtml") continue

            // Skip video-only without audio codec (acodec == none AND vcodec != none)
            // No wait, we NEED video-only formats. Let me re-read...
            // "Drop formats where vcodec != none and acodec == none" - NO this is wrong
            // We need video-only formats. The brief says "Video rows include combined formats but prefer video-only for merges"
            // Let me re-read: "Drop formats where `vcodec != none` and `acodec == none`, and storyboards"
            // Actually I think this means: drop formats where BOTH are none (not useful), and drop storyboards
            // Wait no, let me check the logic again...

            // Actually, looking at the fixtures and brief more carefully:
            // - We want video-only formats (vcodec != none, acodec == none) for video rows
            // - We want audio-only formats (vcodec == none, acodec != none) for audio rows
            // - We want combined formats (both != none) for video rows too
            // - We DON'T want formats with no video and no audio

            val isVideoCapable = vcodec != "none"
            val isAudioOnly = vcodec == "none" && acodec != "none"

            if (isAudioOnly) {
                // Audio format
                val (sizeBytes, sizeIsEstimate) = calculateSize(format, duration)
                audioFormats.add(
                    AudioFormat(
                        formatId = format["format_id"]?.jsonPrimitive?.content ?: "",
                        abrKbps = format["abr"]?.jsonPrimitive?.double?.roundToLong()?.toInt(),
                        codec = mapAudioCodec(acodec),
                        ext = ext,
                        sizeBytes = sizeBytes,
                        sizeIsEstimate = sizeIsEstimate
                    )
                )
            } else if (isVideoCapable) {
                // Video format (may have audio too)
                val height = format["height"]?.jsonPrimitive?.int ?: continue
                val (sizeBytes, sizeIsEstimate) = calculateSize(format, duration)

                videoFormats.add(
                    ParsedVideoFormat(
                        formatId = format["format_id"]?.jsonPrimitive?.content ?: "",
                        height = height,
                        fps = format["fps"]?.jsonPrimitive?.int,
                        vcodec = vcodec,
                        acodec = acodec,
                        ext = ext,
                        hdr = isHdr(format["dynamic_range"]?.jsonPrimitive?.content),
                        sizeBytes = sizeBytes,
                        sizeIsEstimate = sizeIsEstimate,
                        tbr = format["tbr"]?.jsonPrimitive?.double
                    )
                )
            }
        }

        // Sort audio formats by abr descending, group by codec and rounded abr
        val groupedAudio = audioFormats
            .groupBy { Pair(it.codec, it.abrKbps) }
            .map { it.value.first() }
            .sortedWith(compareByDescending(nullsLast()) { it.abrKbps })

        return Pair(groupedAudio, videoFormats)
    }

    private fun selectVideoFormats(
        videoFormats: List<ParsedVideoFormat>,
        audioFormats: List<AudioFormat>
    ): List<VideoFormat> {
        // Group by height
        val byHeight = videoFormats.groupBy { it.height }

        // Find best audio format (highest abr)
        val bestAudio = audioFormats.maxByOrNull { it.abrKbps ?: 0 }

        return byHeight.map { (height, formats) ->
            // Prefer avc1, then vp9, then av01, then highest tbr
            val selected = formats
                .sortedWith(compareBy(
                    { !it.vcodec.startsWith("avc1") },  // avc1 first (false < true)
                    { !it.vcodec.startsWith("vp9") },   // vp9 second
                    { !it.vcodec.startsWith("av01") },  // av01 third
                    { -(it.tbr ?: 0.0) }                // highest tbr
                ))
                .first()

            // Calculate size: for combined formats use their own size, for video-only add best audio
            val hasAudio = selected.acodec != "none"
            val (finalSize, finalIsEstimate) = if (hasAudio) {
                // Combined format: use its own size
                Pair(selected.sizeBytes, selected.sizeIsEstimate)
            } else {
                // Video-only: add best audio size
                val mergedSize = if (selected.sizeBytes != null && bestAudio?.sizeBytes != null) {
                    selected.sizeBytes + bestAudio.sizeBytes
                } else {
                    null
                }
                Pair(mergedSize, selected.sizeIsEstimate || (bestAudio?.sizeIsEstimate == true))
            }

            VideoFormat(
                formatId = selected.formatId,
                height = selected.height,
                fps = selected.fps,
                codec = mapVideoCodec(selected.vcodec),
                ext = selected.ext,
                hdr = selected.hdr,
                sizeBytes = finalSize,
                sizeIsEstimate = finalIsEstimate,
                hasAudio = hasAudio
            )
        }
    }

    private fun calculateSize(
        format: Map<String, JsonElement>,
        duration: Int?
    ): Pair<Long?, Boolean> {
        // Try filesize first
        val filesize = format["filesize"]?.let {
            if (it is JsonNull) null else it.jsonPrimitive.long
        }
        if (filesize != null) {
            return Pair(filesize, false)
        }

        // Try filesize_approx
        val filesizeApprox = format["filesize_approx"]?.let {
            if (it is JsonNull) null else it.jsonPrimitive.long
        }
        if (filesizeApprox != null) {
            return Pair(filesizeApprox, false)
        }

        // Estimate from tbr and duration
        val tbr = format["tbr"]?.jsonPrimitive?.double
        if (tbr != null && duration != null) {
            val estimated = (tbr * 1000 / 8 * duration).roundToLong()
            return Pair(estimated, true)
        }

        return Pair(null, false)
    }

    private fun mapVideoCodec(vcodec: String): String {
        return when {
            vcodec.startsWith("avc1") -> "H.264"
            vcodec.startsWith("vp9") || vcodec.startsWith("vp09") -> "VP9"
            vcodec.startsWith("av01") -> "AV1"
            else -> vcodec
        }
    }

    private fun mapAudioCodec(acodec: String): String {
        return when {
            acodec == "opus" -> "Opus"
            acodec.startsWith("mp4a") -> "AAC"
            else -> acodec
        }
    }

    private fun isHdr(dynamicRange: String?): Boolean {
        return dynamicRange?.startsWith("HDR") == true
    }

    private data class ParsedVideoFormat(
        val formatId: String,
        val height: Int,
        val fps: Int?,
        val vcodec: String,
        val acodec: String,
        val ext: String,
        val hdr: Boolean,
        val sizeBytes: Long?,
        val sizeIsEstimate: Boolean,
        val tbr: Double?
    )
}
