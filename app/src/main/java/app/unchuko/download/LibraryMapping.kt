package app.unchuko.download

import app.unchuko.data.entities.MediaKind
import app.unchuko.engine.Selection
import java.io.File

/** Pure helpers that turn a finished download into library metadata. */
internal object LibraryMapping {
    fun kindOf(selection: Selection): MediaKind = when (selection) {
        is Selection.Audio, is Selection.AudioMp3 -> MediaKind.Audio
        is Selection.Best, is Selection.Video -> MediaKind.Video
    }

    /** e.g. "1080p · MP4", "MP3 · 320 kbps", "Best · MP4", "M4A". Container comes from the real file. */
    fun formatLabel(selection: Selection, file: File): String {
        fun ext(fallback: String) = file.extension.ifEmpty { fallback }.uppercase()
        return when (selection) {
            is Selection.Best -> "Best · ${ext("mp4")}"
            is Selection.Video -> "${selection.height}p · ${ext("mp4")}"
            is Selection.Audio -> ext(selection.ext)
            is Selection.AudioMp3 -> "MP3 · ${selection.bitrateKbps} kbps"
        }
    }

    private val idInName = Regex("""\[([^\[\]]+)]\.[A-Za-z0-9]+$""")

    /** Media id from the yt-dlp output template `%(title)s [%(id)s].%(ext)s`. */
    fun mediaId(file: File): String? = idInName.find(file.name)?.groupValues?.get(1)
}
