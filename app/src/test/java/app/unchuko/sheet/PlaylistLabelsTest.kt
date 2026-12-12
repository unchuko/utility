package app.unchuko.sheet

import app.unchuko.data.entities.MediaKind
import app.unchuko.engine.FakeMediaEngine
import app.unchuko.engine.Selection
import app.unchuko.library.selection.bulkDeleteTitle
import app.unchuko.library.selection.countNoun
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlaylistLabelsTest {
    private val engine = FakeMediaEngine()
    private val presets = PresetResolver(InMemoryPresetDao()) { 1L }
    private val dispatcher = UnconfinedTestDispatcher()

    @Before fun setUp() = Dispatchers.setMain(dispatcher)
    @After fun tearDown() = Dispatchers.resetMain()

    @Test
    fun countNouns() {
        assertEquals("1 video", countNoun(1, MediaKind.Video))
        assertEquals("3 videos", countNoun(3, MediaKind.Video))
        assertEquals("1 song", countNoun(1, MediaKind.Audio))
        assertEquals("20 songs", countNoun(20, MediaKind.Audio))
        assertEquals("1 item", countNoun(1, null))
        assertEquals("0 items", countNoun(0, null))
        assertEquals("Delete 2 songs?", bulkDeleteTitle(2, MediaKind.Audio))
    }

    @Test
    fun playlistKindByPresetAndSite() {
        assertEquals(MediaKind.Video, FormatSheetViewModel.playlistKind(Selection.Best, "youtube.com"))
        assertEquals(MediaKind.Audio, FormatSheetViewModel.playlistKind(Selection.AudioMp3(320), "youtube.com"))
        // Best on a music site still downloads the song.
        listOf("music.youtube.com", "soundcloud.com", "artist.bandcamp.com", "jiosaavn.com", "audiomack.com").forEach {
            assertEquals(it, MediaKind.Audio, FormatSheetViewModel.playlistKind(Selection.Best, it))
        }
        assertNull(FormatSheetViewModel.playlistKind(Selection.Best, null))
        assertNull(FormatSheetViewModel.playlistKind(Selection.Best, ""))
    }

    @Test
    fun buttonNamesTheSite() {
        assertEquals("Download 20 songs from YouTube Music", FormatSheetViewModel.playlistButton(20, MediaKind.Audio, "YouTube Music"))
        assertEquals("Download 1 video from YouTube", FormatSheetViewModel.playlistButton(1, MediaKind.Video, "YouTube"))
        assertEquals("Download 3 items", FormatSheetViewModel.playlistButton(3, null, ""))
    }

    @Test
    fun theSheetButtonFollowsTheSelection() = runTest {
        val url = "https://music.youtube.com/playlist?list=OLAK"
        engine.setInfoFor(url, playlistInfo(url, 20))
        val vm = FormatSheetViewModel(engine, presets, RecordingEnqueuer(), freeSpace = { 41 * GIB }, io = dispatcher)
        vm.load(url)
        assertEquals("Download 20 songs from YouTube Music", vm.state.value.playlist!!.downloadLabel)
        vm.togglePlaylistEntry(0)
        assertEquals("Download 19 songs from YouTube Music", vm.state.value.playlist!!.downloadLabel)
    }

    @Test
    fun aYoutubePlaylistSaysVideosUntilTheMp3Preset() = runTest {
        val url = "https://www.youtube.com/playlist?list=PL1"
        engine.setInfoFor(url, playlistInfo(url, 2))
        val vm = FormatSheetViewModel(engine, presets, RecordingEnqueuer(), freeSpace = { 41 * GIB }, io = dispatcher)
        vm.load(url)
        assertEquals("Download 2 videos from YouTube", vm.state.value.playlist!!.downloadLabel)
        vm.togglePlaylistEntry(0)
        assertEquals("Download 1 video from YouTube", vm.state.value.playlist!!.downloadLabel)
        vm.applyPreset(vm.state.value.presetChips.first { it.kind == PresetChip.Kind.Mp3 })
        assertEquals("Download 1 song from YouTube", vm.state.value.playlist!!.downloadLabel)
    }
}
