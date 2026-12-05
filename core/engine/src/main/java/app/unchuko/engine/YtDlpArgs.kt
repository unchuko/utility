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
                    "-f", "bv*+ba/b",
                    "--merge-output-format", "mp4",
                    "--remux-video", "avi>mkv"
                ))
            }
            is Selection.Video -> {
                args.addAll(listOf(
                    "-f", "${sel.formatId}+bestaudio[ext=m4a]/${sel.formatId}+bestaudio/${sel.formatId}",
                    "--merge-output-format", "mp4",
                    "--remux-video", "avi>mkv"
                ))
            }
            is Selection.Audio -> {
                args.addAll(listOf(
                    "-f", sel.formatId,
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
}
