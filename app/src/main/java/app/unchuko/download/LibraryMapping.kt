package app.unchuko.download

import app.unchuko.data.entities.MediaKind
import app.unchuko.engine.Selection
import java.io.File

/** Pure helpers that turn a finished download into library metadata. */
internal object LibraryMapping {
    /** The kind the selection asked for. Best / Video can still produce an audio file: see the 3-arg [kindOf]. */
    fun kindOf(selection: Selection): MediaKind = when (selection) {
        is Selection.Audio, is Selection.AudioMp3 -> MediaKind.Audio
        is Selection.Best, is Selection.Video -> MediaKind.Video
    }

    /**
     * The kind of the file yt-dlp actually produced (decides Movies vs Music and the Library tab). Best on an
     * audio-only site (JioSaavn, SoundCloud, Bandcamp playlists) falls back to an audio-only format, e.g. `.m4a`.
     * Audio-only extensions decide without I/O; containers that hold either ([AMBIGUOUS_EXT]) ask [hasVideoTrack]
     * (one header read, called at most once). A probe that can't tell (null) keeps the selection's kind.
     */
    fun kindOf(selection: Selection, file: File, hasVideoTrack: (File) -> Boolean?): MediaKind {
        val requested = kindOf(selection)
        if (requested == MediaKind.Audio) return MediaKind.Audio
        val ext = file.extension.lowercase()
        return when (ext) {
            in AUDIO_EXT -> MediaKind.Audio
            in AMBIGUOUS_EXT -> when (hasVideoTrack(file)) {
                false -> MediaKind.Audio
                true, null -> requested
            }
            else -> requested
        }
    }

    /**
     * The collection (and Library kind) a file is published to: an audio-only extension is always Audio, whatever
     * kind was asked for (MediaProvider rejects audio in the Video collection). [MediaStorePublisher] and unhide
     * both use this, so the Library row always matches where the file lives.
     */
    fun collectionKind(file: File, kind: MediaKind): MediaKind =
        if (file.extension.lowercase() in AUDIO_EXT) MediaKind.Audio else kind

    /** Extensions that only ever hold audio. */
    val AUDIO_EXT = setOf("m4a", "m4b", "mp3", "opus", "oga", "flac", "wav", "aac", "mka", "weba", "aiff")

    /** Containers that can hold video or audio only. */
    val AMBIGUOUS_EXT = setOf("webm", "mp4", "mkv", "m4v", "ogg", "mov", "3gp")

    /** e.g. "1080p · MP4", "MP3 · 320 kbps", "Best · MP4", "M4A". Container comes from the real file. */
    fun formatLabel(selection: Selection, file: File, kind: MediaKind = kindOf(selection)): String {
        fun ext(fallback: String) = file.extension.ifEmpty { fallback }.uppercase()
        // Best / Video that came out audio-only: label it like an audio download ("M4A", not "Best · M4A").
        if (kind == MediaKind.Audio && kindOf(selection) == MediaKind.Video) return ext("m4a")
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
