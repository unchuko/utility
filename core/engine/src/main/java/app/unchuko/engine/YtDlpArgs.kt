package app.unchuko.engine

object YtDlpArgs {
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

        // Selection-specific arguments
        when (val sel = r.selection) {
            is Selection.Best -> {
                args.addAll(listOf(
                    "-f", "bv*+ba/b",
                    "--merge-output-format", "mp4",
                    "--remux-video", "mp4/mkv/webm"
                ))
            }
            is Selection.Video -> {
                args.addAll(listOf(
                    "-f", "${sel.formatId}+bestaudio[ext=m4a]/${sel.formatId}+bestaudio/${sel.formatId}",
                    "--merge-output-format", "mp4",
                    "--remux-video", "mp4/mkv/webm"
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
