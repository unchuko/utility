package app.unchuko.engine

import app.unchuko.engine.model.AudioFormat
import app.unchuko.engine.model.MediaInfo
import app.unchuko.engine.model.PlaylistEntry
import app.unchuko.engine.model.VideoFormat
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * Can this phone decode a video stream? [codec] is the display label ("H.264", "VP9", "AV1") or the raw
 * yt-dlp vcodec when unmapped; [width]/[fps] may be unknown.
 */
fun interface VideoPlayability {
    fun canPlay(codec: String, width: Int?, height: Int, fps: Double?): Boolean

    companion object {
        val ALL = VideoPlayability { _, _, _, _ -> true }
    }
}

object MediaInfoParser {
    private val json = Json { ignoreUnknownKeys = true }

    /** Per height, a codec [playability] accepts is preferred over the usual avc1 > vp9 > av01 order. */
    fun parse(jsonString: String, playability: VideoPlayability = VideoPlayability.ALL): MediaInfo {
        val root = json.parseToJsonElement(jsonString).jsonObject

        // Check if it's a playlist
        val type = root["_type"].str()
        if (type == "playlist") {
            return parsePlaylist(root)
        }

        return parseVideo(root, playability)
    }

    private fun parsePlaylist(root: Map<String, JsonElement>): MediaInfo {
        val entries = (root["entries"] as? JsonArray)?.filterIsInstance<JsonObject>()?.map { entry ->
            val url = entry["url"].str() ?: ""
            val id = entry["id"].str() ?: youtubeIdFromUrl(url) ?: ""
            PlaylistEntry(
                url = url,
                title = entry["title"].str() ?: "",
                durationSec = entry["duration"].wholeInt(),
                id = id,
                thumbnailUrl = bestThumbnail(entry) ?: youtubeFallbackThumbnail(entry, url, id),
                uploader = entry["uploader"].str() ?: entry["channel"].str(),
            )
        } ?: emptyList()

        val webpageUrl = root["webpage_url"].str() ?: ""

        return MediaInfo(
            url = webpageUrl,
            id = root["id"].str() ?: "",
            title = root["title"].str() ?: "",
            uploader = root["uploader"].str() ?: root["channel"].str(),
            site = siteDisplayName(siteKey(webpageUrl)),
            durationSec = null,
            thumbnailUrl = bestThumbnail(root) ?: entries.firstNotNullOfOrNull { it.thumbnailUrl },
            videoFormats = emptyList(),
            audioFormats = emptyList(),
            subtitleLangs = emptyList(),
            isPlaylist = true,
            entries = entries
        )
    }

    /** Widest thumbnail no wider than this is preferred: big enough for the Library, not a 4K download. */
    private const val MAX_THUMB_WIDTH = 720
    private val YOUTUBE_ID = Regex("^[A-Za-z0-9_-]{11}$")
    private val WATCH_ID = Regex("[?&]v=([A-Za-z0-9_-]{11})")
    private val SHORT_ID = Regex("youtu\\.be/([A-Za-z0-9_-]{11})")
    private val SHORTS_ID = Regex("/shorts/([A-Za-z0-9_-]{11})")

    /**
     * Flat-playlist entries (and playlist roots) carry a `thumbnails` array rather than `thumbnail`. Picks the
     * widest one ≤ [MAX_THUMB_WIDTH] when sizes are known, else the narrowest sized one, else the last.
     */
    private fun bestThumbnail(obj: Map<String, JsonElement>): String? {
        val thumbs = (obj["thumbnails"] as? JsonArray)?.filterIsInstance<JsonObject>()
            ?.mapNotNull { t -> t["url"].str()?.takeIf { it.isNotBlank() }?.let { it to t["width"].wholeInt() } }
            .orEmpty()
        if (thumbs.isNotEmpty()) {
            val sized = thumbs.mapNotNull { (u, w) -> w?.let { u to it } }
            val pick = sized.filter { it.second <= MAX_THUMB_WIDTH }.maxByOrNull { it.second }?.first
                ?: sized.minByOrNull { it.second }?.first
                ?: thumbs.last().first
            return pick
        }
        return obj["thumbnail"].str()?.takeIf { it.isNotBlank() }
    }

    /**
     * A YouTube video entry without thumbnails still has art at a well-known URL. Only video entries
     * (ie_key Youtube, or a watch / youtu.be / shorts URL): not playlist, channel or browse listings.
     */
    private fun youtubeFallbackThumbnail(entry: Map<String, JsonElement>, url: String, id: String): String? {
        if (!YOUTUBE_ID.matches(id)) return null
        val isVideo = entry["ie_key"].str() == "Youtube" || youtubeIdFromUrl(url) != null
        return if (isVideo) "https://i.ytimg.com/vi/$id/hqdefault.jpg" else null
    }

    private fun isYoutubeUrl(url: String): Boolean =
        url.contains("://") && siteKey(url).let { it == "youtube.com" || it.endsWith(".youtube.com") }

    /** "…watch?v=ID…", "youtu.be/ID" or "…/shorts/ID" → ID. */
    private fun youtubeIdFromUrl(url: String): String? {
        if (!isYoutubeUrl(url)) return null
        return (WATCH_ID.find(url) ?: SHORT_ID.find(url) ?: SHORTS_ID.find(url))?.groupValues?.get(1)
    }

    private fun parseVideo(root: Map<String, JsonElement>, playability: VideoPlayability): MediaInfo {
        val webpageUrl = root["webpage_url"].str() ?: ""
        val duration = root["duration"].wholeInt()

        val formats = (root["formats"] as? JsonArray)?.filterIsInstance<JsonObject>() ?: emptyList()

        // Parse subtitle languages
        val subtitleLangs = (root["subtitles"] as? JsonObject)?.keys?.toList() ?: emptyList()

        // Separate audio and video formats
        val (audioFormats, videoFormatsRaw) = separateFormats(formats, duration)

        // Select one video format per height
        val videoFormats = selectVideoFormats(videoFormatsRaw, audioFormats, playability)

        return MediaInfo(
            url = webpageUrl,
            id = root["id"].str() ?: "",
            title = root["title"].str() ?: "",
            uploader = root["uploader"].str(),
            site = siteDisplayName(siteKey(webpageUrl)),
            durationSec = duration,
            thumbnailUrl = root["thumbnail"].str(),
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
            // yt-dlp semantics: an explicit "none" codec means the stream is absent; a missing/null codec
            // means unknown (JioSaavn sends vcodec "none" and no acodec at all on its audio formats).
            val vcodecRaw = format["vcodec"].str()
            val acodecRaw = format["acodec"].str()
            val vcodec = vcodecRaw ?: "none"
            val acodec = acodecRaw ?: "none"
            val ext = format["ext"].str() ?: ""

            // Skip storyboards
            if (ext == "mhtml") continue

            // Video rows: video-only (merged with audio later) and combined formats, vcodec known and not
            // "none". Audio rows: no video stream and audio not explicitly absent. No video stream means
            // vcodec / video_ext "none", or vcodec missing with a known acodec (as before), or both codecs
            // missing on an audio-only extension. Formats with neither (both "none", storyboards) are dropped.
            val noVideo = vcodecRaw == "none" || format["video_ext"].str() == "none" ||
                (vcodecRaw == null && acodecRaw != null && acodecRaw != "none") ||
                (vcodecRaw == null && acodecRaw == null && ext.lowercase() in AUDIO_ONLY_EXT)
            val isVideoCapable = vcodecRaw != null && !noVideo
            val isAudioOnly = noVideo && acodecRaw != "none"

            if (isAudioOnly) {
                // Audio format
                val (sizeBytes, sizeIsEstimate) = calculateSize(format, duration)
                audioFormats.add(
                    AudioFormat(
                        formatId = format["format_id"].str() ?: "",
                        abrKbps = format["abr"].num()?.roundToLong()?.toInt(),
                        codec = acodecRaw?.let(::mapAudioCodec) ?: ext.uppercase(),
                        ext = ext,
                        sizeBytes = sizeBytes,
                        sizeIsEstimate = sizeIsEstimate
                    )
                )
            } else if (isVideoCapable) {
                // Video format (may have audio too)
                val height = format["height"].wholeInt() ?: continue
                val (sizeBytes, sizeIsEstimate) = calculateSize(format, duration)

                videoFormats.add(
                    ParsedVideoFormat(
                        formatId = format["format_id"].str() ?: "",
                        height = height,
                        fps = format["fps"].roundedInt(),
                        frameRate = format["fps"].num(),
                        vcodec = vcodec,
                        acodec = acodec,
                        ext = ext,
                        hdr = isHdr(format["dynamic_range"].str()),
                        sizeBytes = sizeBytes,
                        sizeIsEstimate = sizeIsEstimate,
                        tbr = format["tbr"].num(),
                        width = format["width"].wholeInt()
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
        audioFormats: List<AudioFormat>,
        playability: VideoPlayability = VideoPlayability.ALL
    ): List<VideoFormat> {
        // Group by height
        val byHeight = videoFormats.groupBy { it.height }

        // Find best audio format (highest abr)
        val bestAudio = audioFormats.maxByOrNull { it.abrKbps ?: 0 }

        return byHeight.map { (height, formats) ->
            // Prefer avc1, then vp9, then av01, then highest tbr
            val selected = formats
                .sortedWith(compareBy(
                    { !playability.canPlay(mapVideoCodec(it.vcodec), it.width, it.height, it.frameRate) },
                    { !it.vcodec.startsWith("avc1") },  // avc1 first (false < true)
                    { !(it.vcodec.startsWith("vp9") || it.vcodec.startsWith("vp09")) },   // vp9 second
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
                hasAudio = hasAudio,
                width = selected.width,
                frameRate = selected.frameRate
            )
        }
    }

    private fun calculateSize(
        format: Map<String, JsonElement>,
        duration: Int?
    ): Pair<Long?, Boolean> {
        // Try filesize first
        val filesize = format["filesize"].num()?.toLong()
        if (filesize != null) {
            return Pair(filesize, false)
        }

        // Try filesize_approx
        val filesizeApprox = format["filesize_approx"].num()?.toLong()
        if (filesizeApprox != null) {
            return Pair(filesizeApprox, false)
        }

        // Estimate from tbr and duration
        val tbr = format["tbr"].num()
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

    /** Extensions that only ever hold audio (a format with no codec info on one of these is audio). */
    private val AUDIO_ONLY_EXT = setOf("m4a", "m4b", "mp3", "opus", "oga", "flac", "wav", "aac", "mka", "weba", "aiff")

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
        val tbr: Double?,
        val width: Int? = null,
        val frameRate: Double? = null
    )

    // yt-dlp emits JSON null for unknown fields and decimals for durations/fps; these never throw.
    // (JsonNull is a JsonPrimitive whose .content is "null"; contentOrNull/doubleOrNull handle it.)
    private fun JsonElement?.str(): String? = (this as? JsonPrimitive)?.contentOrNull
    private fun JsonElement?.num(): Double? = (this as? JsonPrimitive)?.doubleOrNull?.takeIf { it.isFinite() }
    /** Whole seconds/pixels: truncates (212.5 s → 212). */
    private fun JsonElement?.wholeInt(): Int? = num()?.toInt()
    /** Rates like fps: rounds (29.97 → 30). */
    private fun JsonElement?.roundedInt(): Int? = num()?.roundToInt()
}
