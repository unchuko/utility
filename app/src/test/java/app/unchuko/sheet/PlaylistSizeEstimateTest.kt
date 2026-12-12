package app.unchuko.sheet

import app.unchuko.engine.DeviceVideoCap
import app.unchuko.engine.FakeMediaEngine
import app.unchuko.engine.Selection
import app.unchuko.engine.model.MediaInfo
import app.unchuko.engine.model.PlaylistEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlaylistSizeEstimateTest {
    private val engine = FakeMediaEngine()
    private val presets = PresetResolver(InMemoryPresetDao()) { 1L }
    private val dispatcher = UnconfinedTestDispatcher()

    @Before fun setUp() = Dispatchers.setMain(dispatcher)
    @After fun tearDown() = Dispatchers.resetMain()

    private fun entries(vararg durations: Int?) = durations.mapIndexed { i, d -> PlaylistEntry("https://x/$i", "E$i", d) }

    @Test
    fun mp3IsExact320Kbps() {
        val e = PlaylistSizeEstimate.estimate(entries(100, 200), listOf(0, 1), PlaylistSizeEstimate.kbpsFor(Selection.AudioMp3(320), null, false))
        assertEquals(PlaylistSizeEstimate.Estimate(300L * 320 * 1000 / 8, 0), e)
    }

    @Test
    fun bestFollowsTheHeightTierCappedByTheDecoder() {
        fun kbps(h: Int?) = PlaylistSizeEstimate.kbpsFor(Selection.Best, h, musicSite = false)
        assertEquals(20_000, kbps(null))
        assertEquals(20_000, kbps(2160))
        assertEquals(9_000, kbps(1440))
        assertEquals(5_000, kbps(1080))
        assertEquals(5_000, kbps(1200))
        assertEquals(2_500, kbps(720))
        assertEquals(1_200, kbps(480))
        assertEquals(1_200, kbps(360))
    }

    @Test
    fun bestOnAMusicSiteIsAudioSized() {
        assertEquals(160, PlaylistSizeEstimate.kbpsFor(Selection.Best, 2160, musicSite = true))
        assertEquals(320, PlaylistSizeEstimate.kbpsFor(Selection.AudioMp3(320), null, musicSite = true))
    }

    @Test
    fun entriesWithoutDurationAreCountedAsUnknown() {
        val e = PlaylistSizeEstimate.estimate(entries(60, null, 0, 60), listOf(0, 1, 2, 3, 99), 8)
        assertEquals(PlaylistSizeEstimate.Estimate(120L * 1000, 3), e)
        assertEquals("≈ 117 MB +3 unknown · 41 GB free", PlaylistSizeEstimate.line(PlaylistSizeEstimate.Estimate(117 * MIB, 3), 5, 41 * GIB).first)
        assertEquals("Size unknown · 41 GB free" to false, PlaylistSizeEstimate.line(PlaylistSizeEstimate.Estimate(0, 2), 2, 41 * GIB))
        assertEquals("41 GB free" to false, PlaylistSizeEstimate.line(PlaylistSizeEstimate.Estimate(0, 0), 0, 41 * GIB))
    }

    @Test
    fun moreThanFreeSpaceIsAWarning() {
        val (line, warning) = PlaylistSizeEstimate.line(PlaylistSizeEstimate.Estimate(52 * GIB, 0), 10, 41 * GIB)
        assertEquals("Not enough space — needs ≈ 52 GB, 41 GB free", line)
        assertTrue(warning)
        assertEquals("≈ 1.2 GB · 41 GB free" to false, PlaylistSizeEstimate.line(PlaylistSizeEstimate.Estimate(1229 * MIB, 0), 10, 41 * GIB))
    }

    private fun playlist(url: String, durations: List<Int?>) = MediaInfo(
        url = url, id = "PL", title = "P", uploader = null, site = "YouTube", durationSec = null, thumbnailUrl = null,
        videoFormats = emptyList(), audioFormats = emptyList(), subtitleLangs = emptyList(), isPlaylist = true,
        entries = durations.mapIndexed { i, d -> PlaylistEntry("https://www.youtube.com/watch?v=v$i", "V$i", d) },
    )

    @Test
    fun theSheetEstimateFollowsSelectionAndPreset() = runTest {
        val url = "https://www.youtube.com/playlist?list=PL"
        // 3 × 1000 s; the phone decodes up to 1080p → 5 Mbps → 625 MB per entry.
        engine.setInfoFor(url, playlist(url, listOf(1000, 1000, 1000, null)))
        var capCalls = 0
        val vm = FormatSheetViewModel(
            engine, presets, RecordingEnqueuer(), freeSpace = { 41 * GIB }, io = dispatcher,
            videoCap = { capCalls++; DeviceVideoCap(avc = 1080) },
        )
        vm.load(url)
        fun p() = vm.state.value.playlist!!

        assertEquals("≈ 1.7 GB +1 unknown · 41 GB free", p().sizeLine) // 1,875,000,000 B
        assertFalse(p().sizeIsWarning)

        vm.togglePlaylistEntry(3)
        vm.togglePlaylistEntry(0)
        assertEquals("≈ 1.2 GB · 41 GB free", p().sizeLine) // 1,250,000,000 B

        vm.applyPreset(vm.state.value.presetChips.first { it.kind == PresetChip.Kind.Mp3 })
        assertEquals("≈ 76 MB · 41 GB free", p().sizeLine) // 2,000 s × 320 kbps = 80,000,000 B

        vm.setPlaylistFilter(PlaylistFilter.Short) // none of the selected is < 10 min
        assertEquals("41 GB free", p().sizeLine)
        assertEquals(1, capCalls) // read once at load, not per change
    }

    @Test
    fun theSheetWarnsWhenTheEstimateIsOverFreeSpace() = runTest {
        val url = "https://www.youtube.com/playlist?list=PL"
        engine.setInfoFor(url, playlist(url, List(10) { 3600 })) // 10 h at 20 Mbps (uncapped) ≈ 83 GB
        val vm = FormatSheetViewModel(engine, presets, RecordingEnqueuer(), freeSpace = { 41 * GIB }, io = dispatcher)
        vm.load(url)

        val p = vm.state.value.playlist!!
        assertTrue(p.sizeIsWarning)
        assertTrue(p.sizeLine!!, p.sizeLine!!.startsWith("Not enough space — needs ≈ 83 GB"))
        assertEquals(10, p.count) // a warning, not a block
    }

    @Test
    fun unknownFreeSpaceIsLeftOutAndNeverWarns() {
        assertEquals("≈ 1.2 GB" to false, PlaylistSizeEstimate.line(PlaylistSizeEstimate.Estimate(1229 * MIB, 0), 10, null))
        assertEquals("≈ 52 GB" to false, PlaylistSizeEstimate.line(PlaylistSizeEstimate.Estimate(52 * GIB, 0), 10, null))
        assertEquals("Size unknown" to false, PlaylistSizeEstimate.line(PlaylistSizeEstimate.Estimate(0, 1), 1, null))
        assertEquals("" to false, PlaylistSizeEstimate.line(PlaylistSizeEstimate.Estimate(0, 0), 0, null))
    }

    @Test
    fun theSheetLeavesFreeSpaceOutWhenItCantBeRead() = runTest {
        val url = "https://www.youtube.com/playlist?list=PL"
        engine.setInfoFor(url, playlist(url, listOf(1000)))
        val vm = FormatSheetViewModel(engine, presets, RecordingEnqueuer(), freeSpace = { error("no StatFs") }, io = dispatcher)
        vm.load(url)
        assertEquals("≈ 2.3 GB", vm.state.value.playlist!!.sizeLine) // 1000 s × 20 Mbps (uncapped)
    }
}
