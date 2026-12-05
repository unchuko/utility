package app.unchuko.data.settings

/** How a Library segment lays out its items. */
enum class LibraryViewMode {
    Grid,
    List;

    /** The other mode (what the header toggle switches to). */
    fun toggled(): LibraryViewMode = if (this == Grid) List else Grid

    companion object {
        /** Stored value back to a mode; unknown or missing values fall back to [default]. */
        fun parse(value: String?, default: LibraryViewMode): LibraryViewMode =
            entries.firstOrNull { it.name == value } ?: default
    }
}

/** The Library view mode, remembered per segment. Defaults: Videos as a grid, Music as a list. */
data class LibraryViewModes(
    val videos: LibraryViewMode = LibraryViewMode.Grid,
    val music: LibraryViewMode = LibraryViewMode.List,
) {
    /** Mode for a Library segment index (0 = Videos, 1 = Music). */
    fun forSegment(segment: Int): LibraryViewMode = if (segment == MUSIC_SEGMENT) music else videos

    /** A copy with [segment]'s mode set to [mode]; the other segment keeps its own. */
    fun with(segment: Int, mode: LibraryViewMode): LibraryViewModes =
        if (segment == MUSIC_SEGMENT) copy(music = mode) else copy(videos = mode)

    companion object {
        const val MUSIC_SEGMENT = 1
    }
}
