package app.unchuko.engine

import app.unchuko.engine.model.MediaInfo

object YtDlpArgs {
    /**
     * Builds arguments for fetchInfo calls with optional YouTube fast fetch optimization.
     *
     * @param url The URL to fetch info from
     * @param cookiesPath Optional path to cookies file
     * @param cacheDir Base cache directory (yt-dlp subdirectory will be appended)
     * @param fastYoutube If true, adds player_skip=js for YouTube URLs
     * @return List of yt-dlp arguments
     */
    fun fetchArgs(
        url: String,
        cookiesPath: String?,
        cacheDir: String,
        fastYoutube: Boolean = true
    ): List<String> {
        val args = mutableListOf<String>()

        // Basic fetch arguments
        args.addAll(listOf("-J", "--flat-playlist"))

        // Cache directory
        args.addAll(listOf("--cache-dir", "$cacheDir/yt-dlp"))

        // YouTube fast fetch optimization
        if (fastYoutube && isYouTubeUrl(url)) {
            args.addAll(listOf("--extractor-args", "youtube:player_skip=js"))
        }

        // Cookies
        cookiesPath?.let { args.addAll(listOf("--cookies", it)) }

        return args
    }

    /**
     * Determines if a retry without player_skip is needed.
     * Only retries when player_skip could be the cause: ExtractorOutdated, Unknown, or empty formats.
     * Does NOT retry on errors unrelated to player_skip: NeedsLogin, GeoBlocked, Unsupported, Network, NoSpace.
     * Does NOT retry on CancellationException (user cancelled).
     *
     * @param result The Result from a fetchInfo attempt
     * @return true if should retry (retriable failure OR non-playlist with zero formats)
     */
    fun shouldRetryFull(result: Result<MediaInfo>): Boolean {
        result.exceptionOrNull()?.let { ex ->
            // Never retry on cancellation
            if (ex is kotlinx.coroutines.CancellationException) return false

            if (ex is EngineFailure) {
                // Only retry on ExtractorOutdated or Unknown, not on user/network/policy errors
                return ex.kind == DownloadErrorKind.ExtractorOutdated || ex.kind == DownloadErrorKind.Unknown
            }
            // Non-EngineFailure exceptions (e.g., unexpected crashes) → retry
            return true
        }
        // Success: retry if non-playlist with zero formats
        return result.getOrNull()?.let { info ->
            !info.isPlaylist && info.videoFormats.isEmpty() && info.audioFormats.isEmpty()
        } ?: false
    }

    private fun isYouTubeUrl(url: String): Boolean {
        val key = siteKey(url)
        return key == "youtube.com" || key == "music.youtube.com" || key == "youtube-nocookie.com"
    }

    /**
     * yt-dlp `-f` for Best. Uncapped: `bv*+ba/b`. Capped: one alternative per decodable codec, tallest cap first
     * (ties: avc1, vp9, av01), each `bv*[height<=H][vcodec^=X]+ba`; yt-dlp takes the first alternative that
     * resolves, best within it. Then combined `b[height<=max]`, then the uncapped form so something downloads.
     */
    fun bestFormat(cap: DeviceVideoCap?): String {
        val max = cap?.maxHeight ?: return "bv*+ba/b"
        val order = listOf("avc1" to cap.avc, "vp9" to cap.vp9, "av01" to cap.av1)
            .filter { it.second != null }
            .sortedByDescending { it.second }
        val alts = order.flatMap { (codec, h) ->
            val prefixes = if (codec == "vp9") listOf("vp9", "vp09") else listOf(codec)
            prefixes.map { "bv*[height<=$h][vcodec^=$it]+ba" }
        }
        return (alts + "b[height<=$max]" + "bv*+ba" + "b").joinToString("/")
    }

    fun build(r: DownloadRequest): List<String> {
        val args = mutableListOf<String>()

        // Common arguments
        args.addAll(listOf(
            "--newline",
            "--no-mtime",
            "--continue",
            "--windows-filenames",
            "--trim-filenames", "150",
            "--embed-metadata",
            "-o", "${r.outputDir}/%(title).150B [%(id)s].%(ext)s",
            "--print", "after_move:filepath"
        ))

        // Cache directory
        r.cacheDir?.let { cacheDir ->
            args.addAll(listOf("--cache-dir", "$cacheDir/yt-dlp"))
        }

        // Selection-specific arguments
        when (val sel = r.selection) {
            is Selection.Best -> {
                args.addAll(listOf(
                    "-f", bestFormat(r.videoCap),
                    "--merge-output-format", "mp4",
                    "--remux-video", "avi>mkv"
                ))
            }
            is Selection.Video -> {
                args.addAll(listOf(
                    "-f", videoFormat(sel, r.videoCap),
                    "--merge-output-format", "mp4",
                    "--remux-video", "avi>mkv"
                ))
            }
            is Selection.Audio -> {
                args.addAll(listOf(
                    "-f", audioFormat(sel),
                    "--embed-thumbnail"
                ))
            }
            is Selection.AudioMp3 -> {
                args.addAll(listOf(
                    "-f", "ba",
                    "-x",
                    "--audio-format", "mp3",
                    "--audio-quality", "${sel.bitrateKbps}K",
                    "--embed-thumbnail"
                ))
            }
        }

        // Trim arguments
        r.trim?.let { trim ->
            args.addAll(listOf(
                "--download-sections", "*${trim.startSec}-${trim.endSec}",
                "--force-keyframes-at-cuts"
            ))
        }

        // Subtitles (only for Best and Video selections)
        if (r.subtitlesLang != null && (r.selection is Selection.Best || r.selection is Selection.Video)) {
            args.addAll(listOf(
                "--write-subs",
                "--sub-langs", r.subtitlesLang,
                "--convert-subs", "vtt"
                // No --embed-subs (Ruling R24): the HTML player loads the .vtt sidecar.
            ))
        }

        // Cookies
        r.cookiesPath?.let { path ->
            args.addAll(listOf("--cookies", path))
        }

        // URL goes last
        args.add(r.url)

        return args
    }

    /**
     * The picked format id first. Ids come from the sheet's fetch (fast YouTube fetch uses player_skip=js,
     * the download doesn't), so on a later run or Retry the id can be gone ("Requested format is not
     * available"). Then fall back to the same height, then the nearest lower height.
     *
     * With [cap] (this phone's decoders), the fallbacks only name codecs it decodes: at the same height each
     * decodable codec (avc1, vp9, av01), then lower heights per codec within its limit, then a combined
     * stream; a codec it can't decode is only reached by the last-resort generic forms. yt-dlp's own sort
     * would otherwise prefer AV1 at the same height.
     */
    fun videoFormat(sel: Selection.Video, cap: DeviceVideoCap? = null): String {
        val id = sel.formatId
        val h = sel.height
        val picked = listOf("$id+bestaudio[ext=m4a]", "$id+bestaudio", id)
        if (cap?.maxHeight == null) {
            return (picked + listOf(
                "bv*[height=$h][ext=${sel.ext}]+ba", "bv*[height=$h]+ba", "b[height=$h]",
                "bv*[height<=$h]+ba", "b[height<=$h]",
            )).joinToString("/")
        }
        val codecs = listOf("avc1" to cap.avc, "vp9" to cap.vp9, "av01" to cap.av1).filter { it.second != null }
        fun prefixes(codec: String) = if (codec == "vp9") listOf("vp9", "vp09") else listOf(codec)
        val sameHeight = codecs.filter { it.second!! >= h }
            .flatMap { (c, _) -> prefixes(c).map { "bv*[height=$h][vcodec^=$it]+ba" } }
        val lower = codecs.map { (c, max) -> c to minOf(h, max!!) }
            .sortedByDescending { it.second } // stable: ties keep avc1, vp9, av01
            .flatMap { (c, limit) -> prefixes(c).map { "bv*[height<=$limit][vcodec^=$it]+ba" } }
        val lastResort = listOf("b[height<=$h]", "bv*[height<=$h]+ba")
        return (picked + sameHeight + lower + lastResort).joinToString("/")
    }

    /** The picked audio id, then the best audio in the same container, then any best audio. */
    fun audioFormat(sel: Selection.Audio): String = "${sel.formatId}/ba[ext=${sel.ext}]/ba"
}
