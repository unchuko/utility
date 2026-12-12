package app.unchuko.sheet

import app.unchuko.data.entities.LibraryItem
import app.unchuko.data.entities.MediaKind
import app.unchuko.engine.FakeMediaEngine
import app.unchuko.engine.model.MediaInfo
import app.unchuko.engine.model.PlaylistEntry
import app.unchuko.library.FakeLibraryDao
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** "Already in your library" in the share sheet: playlist entries start unchecked, single links get a note. */
@OptIn(ExperimentalCoroutinesApi::class)
class FormatSheetDuplicatesTest {
    private val engine = FakeMediaEngine()
    private val presets = PresetResolver(InMemoryPresetDao()) { 1L }
    private val queue = RecordingEnqueuer()
    private val dispatcher = UnconfinedTestDispatcher()
    private val library = FakeLibraryDao()
    private var activeTasks = listOf<String>()
    private val missing = mutableSetOf<Long>()
    private val existenceChecks = mutableListOf<Long>()

    @Before fun setUp() = Dispatchers.setMain(dispatcher)
    @After fun tearDown() = Dispatchers.resetMain()

    private val matcher = LibraryMatcher(
        library = library,
        activeTaskUrls = { activeTasks },
        fileExists = { existenceChecks += it.id; it.id !in missing },
    )

    private fun vm() = FormatSheetViewModel(engine, presets, queue, freeSpace = { 41 * GIB }, io = dispatcher, matcher = matcher)

    /** 11-character YouTube ids: "id000000001"… */
    private fun ytId(n: Int) = "id" + n.toString().padStart(9, '0')

    private fun ytPlaylist(url: String, count: Int, withIds: Boolean = true) = MediaInfo(
        url = url, id = "PL1", title = "Mix", uploader = null, site = "YouTube", durationSec = null, thumbnailUrl = null,
        videoFormats = emptyList(), audioFormats = emptyList(), subtitleLangs = emptyList(), isPlaylist = true,
        entries = (1..count).map {
            PlaylistEntry("https://www.youtube.com/watch?v=${ytId(it)}", "Track $it", 200, id = if (withIds) ytId(it) else "")
        },
    )

    private fun owned(id: Long, mediaId: String, site: String = "youtube.com", hidden: Boolean = false, title: String = "Owned $id") =
        LibraryItem(
            id = id, sourceUrl = "https://$site/watch?v=$mediaId", mediaId = mediaId, title = title, uploader = null,
            site = site, kind = MediaKind.Video, contentUri = "content://media/$id", thumbnailUri = null, durationSec = 200,
            sizeBytes = 1, formatLabel = "720p", addedAt = id, isHidden = hidden,
        )

    private suspend fun loaded(info: MediaInfo): FormatSheetViewModel {
        engine.setInfoFor(info.url, info)
        return vm().also { it.load(info.url) }
    }

    @Test
    fun duplicatesStartUncheckedWithTheirReason() = runTest {
        library.insert(owned(0, ytId(2)))
        library.insert(owned(0, ytId(4)))
        library.insert(owned(0, ytId(5)))
        activeTasks = listOf("https://youtu.be/${ytId(3)}?si=share")

        val vm = loaded(ytPlaylist("https://www.youtube.com/playlist?list=PL1", 6))

        val p = vm.state.value.playlist!!
        assertEquals(setOf(0, 5), p.selected)
        assertEquals(
            mapOf(1 to AlreadyHave.Downloaded, 2 to AlreadyHave.Downloading, 3 to AlreadyHave.Downloaded, 4 to AlreadyHave.Downloaded),
            p.duplicates,
        )
        assertEquals("Already downloaded", AlreadyHave.Downloaded.rowLabel)
        assertEquals("Downloading", AlreadyHave.Downloading.rowLabel)
        assertEquals("3 already in your library, 1 downloading — unchecked", p.duplicatesLine)
        assertEquals(2, p.count)
    }

    @Test
    fun aRecheckedDuplicateIsQueued() = runTest {
        library.insert(owned(0, ytId(2)))
        val vm = loaded(ytPlaylist("https://www.youtube.com/playlist?list=PL1", 3))

        vm.togglePlaylistEntry(1)
        vm.confirmPlaylist()

        assertEquals(listOf(ytId(1), ytId(2), ytId(3)), queue.calls.map { it.first.id })
        assertEquals("1 already in your library", vm.state.value.playlist!!.duplicatesLine)
    }

    @Test
    fun youtubeYoutubeMusicAndShortLinksAreOneMedia() = runTest {
        // Downloaded from YouTube Music; the playlist is on youtube.com with youtu.be entry links and no ids.
        library.insert(owned(0, ytId(1), site = "music.youtube.com"))
        val url = "https://www.youtube.com/playlist?list=PL2"
        val info = ytPlaylist(url, 2, withIds = false).let { i ->
            i.copy(entries = i.entries.mapIndexed { n, e -> e.copy(url = "https://youtu.be/${ytId(n + 1)}") })
        }

        val vm = loaded(info)

        assertEquals(mapOf(0 to AlreadyHave.Downloaded), vm.state.value.playlist!!.duplicates)
    }

    @Test
    fun aHiddenMatchCountsButNeverShowsTheLibraryTitle() = runTest {
        library.insert(owned(0, ytId(1), hidden = true, title = "Private title"))

        val vm = loaded(ytPlaylist("https://music.youtube.com/playlist?list=PL3", 2))

        val s = vm.state.value
        assertEquals(mapOf(0 to AlreadyHave.Downloaded), s.playlist!!.duplicates)
        assertEquals("Track 1", s.info!!.entries[0].title) // the playlist's own title, as listed
        assertFalse(s.toString().contains("Private title"))
    }

    @Test
    fun anItemWhoseFileIsGoneIsNotADuplicate() = runTest {
        val gone = library.insert(owned(0, ytId(1)))
        library.insert(owned(0, ytId(9))) // not in the playlist: its file is never checked
        missing += gone

        val vm = loaded(ytPlaylist("https://www.youtube.com/playlist?list=PL1", 3))

        assertEquals(emptyMap<Int, AlreadyHave>(), vm.state.value.playlist!!.duplicates)
        assertEquals(setOf(0, 1, 2), vm.state.value.playlist!!.selected)
        assertNull(vm.state.value.playlist!!.duplicatesLine)
        assertEquals(listOf(gone), existenceChecks)
    }

    @Test
    fun onlyActiveTasksCountAsDownloading() = runTest {
        // activeUrls() returns Queued/Running/Paused only (DaoTest); a matching one marks the entry.
        activeTasks = listOf("https://music.youtube.com/watch?v=${ytId(2)}")

        val vm = loaded(ytPlaylist("https://www.youtube.com/playlist?list=PL1", 2))

        assertEquals(mapOf(1 to AlreadyHave.Downloading), vm.state.value.playlist!!.duplicates)
        assertEquals("1 already downloading — unchecked", vm.state.value.playlist!!.duplicatesLine)
    }

    @Test
    fun withoutAnIdTheNormalizedUrlMatches() = runTest {
        library.insert(
            owned(0, "123").copy(site = "soundcloud.com", sourceUrl = "https://soundcloud.com/a/track-1")
        )
        val url = "https://soundcloud.com/a/sets/s"
        val info = ytPlaylist(url, 1).copy(
            entries = listOf(PlaylistEntry("https://soundcloud.com/a/track-1", "Track 1", 200), PlaylistEntry("https://soundcloud.com/a/track-2", "Track 2", 200)),
        )

        val vm = loaded(info)

        assertEquals(mapOf(0 to AlreadyHave.Downloaded), vm.state.value.playlist!!.duplicates)
    }

    @Test
    fun theSameTitleIsNeverAMatch() = runTest {
        library.insert(owned(0, "other-id", title = "Track 1"))

        val vm = loaded(ytPlaylist("https://www.youtube.com/playlist?list=PL1", 1))

        assertTrue(vm.state.value.playlist!!.duplicates.isEmpty())
    }

    @Test
    fun aBigPlaylistIsOneLookup() = runTest {
        library.insert(owned(0, ytId(400)))

        val vm = loaded(ytPlaylist("https://www.youtube.com/playlist?list=PL1", 600))

        assertEquals(1, library.findCalls)
        assertEquals(setOf(399), vm.state.value.playlist!!.duplicates.keys)
        assertEquals(599, vm.state.value.playlist!!.count)
    }

    @Test
    fun selectAllLeavesDuplicatesOutUntilEverythingElseIsSelected() = runTest {
        library.insert(owned(0, ytId(1)))
        val vm = loaded(ytPlaylist("https://www.youtube.com/playlist?list=PL1", 3))
        fun selected() = vm.state.value.playlist!!.selected

        vm.togglePlaylistEntry(2)
        assertEquals(setOf(1), selected())
        vm.selectAllVisible() // others not all selected → select the others only
        assertEquals(setOf(1, 2), selected())
        vm.selectAllVisible() // every other entry selected → the duplicates too
        assertEquals(setOf(0, 1, 2), selected())
        vm.selectAllVisible() // everything selected → clear
        assertEquals(emptySet<Int>(), selected())
        vm.selectAllVisible()
        assertEquals(setOf(1, 2), selected())
    }

    @Test
    fun selectAllStepRule() {
        val visible = setOf(0, 1, 2, 3)
        val dupes = setOf(0)
        assertEquals(setOf(1, 2, 3), FormatSheetViewModel.selectAllStep(setOf(2), visible, dupes))
        assertEquals(setOf(0, 2, 3), FormatSheetViewModel.selectAllStep(setOf(0), setOf(0, 2, 3), dupes))
        assertEquals(visible, FormatSheetViewModel.selectAllStep(setOf(1, 2, 3), visible, dupes))
        assertEquals(setOf(9), FormatSheetViewModel.selectAllStep(visible + 9, visible, dupes))
        // No duplicates: the plain toggle.
        assertEquals(visible, FormatSheetViewModel.selectAllStep(emptySet(), visible, emptySet()))
        assertEquals(emptySet<Int>(), FormatSheetViewModel.selectAllStep(visible, visible, emptySet()))
    }

    @Test
    fun aSingleLinkInTheLibraryGetsANoteAndStaysDownloadable() = runTest {
        library.insert(owned(0, "abc"))
        engine.setInfoFor("https://youtu.be/abc", sampleInfo())
        val vm = vm()
        vm.load("https://youtu.be/abc")

        val s = vm.state.value
        assertEquals(AlreadyHave.Downloaded, s.alreadyHave)
        assertEquals("Already in your library", FormatSheetViewModel.alreadyHaveNote(s.alreadyHave))
        assertTrue(s.canDownload)
        assertTrue(vm.download().isNotEmpty())
    }

    @Test
    fun aNewSingleLinkHasNoNote() = runTest {
        engine.setInfoFor("https://youtu.be/abc", sampleInfo())
        val vm = vm()
        vm.load("https://youtu.be/abc")
        assertNull(vm.state.value.alreadyHave)
        assertNull(FormatSheetViewModel.alreadyHaveNote(null))
    }

    @Test
    fun aFailingLookupJustMeansNoDuplicates() = runTest {
        val broken = LibraryMatcher(library, activeTaskUrls = { error("db closed") }, fileExists = { true })
        val url = "https://www.youtube.com/playlist?list=PL1"
        engine.setInfoFor(url, ytPlaylist(url, 2))
        val vm = FormatSheetViewModel(engine, presets, queue, freeSpace = { 41 * GIB }, io = dispatcher, matcher = broken)
        vm.load(url)
        assertEquals(setOf(0, 1), vm.state.value.playlist!!.selected)
    }
}
