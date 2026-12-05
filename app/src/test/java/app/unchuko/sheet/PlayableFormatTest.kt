package app.unchuko.sheet

import app.unchuko.engine.FakeMediaEngine
import app.unchuko.engine.Selection
import app.unchuko.engine.model.VideoFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/** "Best" and presets prefer formats this phone can decode (4K VP9 on a phone whose VP9 decoder stops at 1440p). */
@OptIn(ExperimentalCoroutinesApi::class)
class PlayableFormatTest {
    private val no4k: (VideoFormat) -> Boolean = { it.height < 2160 }
    private val nothing: (VideoFormat) -> Boolean = { false }
    private val dispatcher = UnconfinedTestDispatcher()

    @Before fun setUp() = Dispatchers.setMain(dispatcher)
    @After fun tearDown() = Dispatchers.resetMain()

    @Test
    fun bestSkipsUnplayable() {
        assertEquals(setOf("v:137"), FormatSheetViewModel.rowsFor(Selection.Best, sampleInfo(), no4k))
    }

    @Test
    fun bestFallsBackToUnplayableWhenNothingPlays() {
        assertEquals(setOf("v:313"), FormatSheetViewModel.rowsFor(Selection.Best, sampleInfo(), nothing))
    }

    @Test
    fun presetAtUnplayableHeightPicksBestPlayableBelow() {
        val preset = Selection.Video("313", 2160, "mp4")
        assertEquals(setOf("v:137"), FormatSheetViewModel.rowsFor(preset, sampleInfo(), no4k))
    }

    @Test
    fun presetWithoutPlayableKeepsOldMatch() {
        val preset = Selection.Video("313", 2160, "mp4")
        assertEquals(setOf("v:313"), FormatSheetViewModel.rowsFor(preset, sampleInfo(), nothing))
    }

    @Test
    fun playablePresetUnchanged() {
        val preset = Selection.Video("136", 720, "mp4")
        assertEquals(setOf("v:136"), FormatSheetViewModel.rowsFor(preset, sampleInfo(), no4k))
    }

    @Test
    fun sheetMarksUnplayableRowsAndDefaultsToPlayableBest() = runTest {
        val engine = FakeMediaEngine()
        engine.setInfoFor("https://youtu.be/abc", sampleInfo())
        val vm = FormatSheetViewModel(
            engine, PresetResolver(InMemoryPresetDao()) { 1L }, RecordingEnqueuer(),
            freeSpace = { Long.MAX_VALUE }, io = dispatcher, canPlay = no4k,
        )
        vm.load("https://youtu.be/abc")
        val s = vm.state.value
        assertEquals(setOf("v:313"), s.unplayable)
        assertEquals(setOf("v:137"), s.selected)
        // Still downloadable on purpose.
        vm.toggle("v:313")
        assertEquals(setOf("v:137", "v:313"), vm.state.value.selected)
    }

    @Test
    fun playlistBestCarriesDeviceCap() = runTest {
        val engine = FakeMediaEngine()
        val url = "https://youtube.com/playlist?list=x"
        engine.setInfoFor(url, playlistInfo(url, 2))
        val queue = RecordingEnqueuer()
        val cap = app.unchuko.engine.DeviceVideoCap(avc = 1080, vp9 = 1440)
        val vm = FormatSheetViewModel(
            engine, PresetResolver(InMemoryPresetDao()) { 1L }, queue,
            freeSpace = { Long.MAX_VALUE }, io = dispatcher, videoCap = { cap },
        )
        vm.load(url)
        vm.confirmPlaylist()
        assertEquals(2, queue.calls.size)
        queue.calls.map { it.second }.forEach {
            assertEquals(Selection.Best, it.selection)
            assertEquals(cap, it.videoCap)
        }
    }
}
