package app.unchuko.data.settings

import org.junit.Test
import kotlin.test.assertEquals

class LibraryViewModesTest {
    @Test
    fun defaultsAreGridForVideosAndListForMusic() {
        val modes = LibraryViewModes()
        assertEquals(LibraryViewMode.Grid, modes.forSegment(0))
        assertEquals(LibraryViewMode.List, modes.forSegment(1))
    }

    @Test
    fun settingOneSegmentKeepsTheOther() {
        val modes = LibraryViewModes().with(0, LibraryViewMode.List)
        assertEquals(LibraryViewMode.List, modes.forSegment(0))
        assertEquals(LibraryViewMode.List, modes.forSegment(1))

        val back = modes.with(1, LibraryViewMode.Grid)
        assertEquals(LibraryViewMode.List, back.forSegment(0))
        assertEquals(LibraryViewMode.Grid, back.forSegment(1))
    }

    @Test
    fun toggledFlipsTheMode() {
        assertEquals(LibraryViewMode.List, LibraryViewMode.Grid.toggled())
        assertEquals(LibraryViewMode.Grid, LibraryViewMode.List.toggled())
    }

    @Test
    fun storedValuesRoundTripAndUnknownFallsBackToDefault() {
        LibraryViewMode.entries.forEach {
            assertEquals(it, LibraryViewMode.parse(it.name, default = it.toggled()))
        }
        assertEquals(LibraryViewMode.List, LibraryViewMode.parse(null, LibraryViewMode.List))
        assertEquals(LibraryViewMode.Grid, LibraryViewMode.parse("Carousel", LibraryViewMode.Grid))
    }
}
