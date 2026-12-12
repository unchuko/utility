package app.unchuko.sheet

import app.unchuko.download.Enqueuer
import app.unchuko.download.ErrorCopy
import app.unchuko.engine.DownloadErrorKind
import app.unchuko.engine.DownloadRequest
import app.unchuko.engine.EngineFailure
import app.unchuko.engine.FakeMediaEngine
import app.unchuko.engine.MediaEngine
import app.unchuko.engine.Selection
import app.unchuko.engine.TrimRange
import app.unchuko.engine.model.MediaInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class FormatSheetViewModelTest {
    private val engine = FakeMediaEngine()
    private val dao = InMemoryPresetDao()
    private val presets = PresetResolver(dao) { 1L }
    private val queue = RecordingEnqueuer()

    private val dispatcher = UnconfinedTestDispatcher()

    @Before fun setUp() = Dispatchers.setMain(dispatcher)
    @After fun tearDown() = Dispatchers.resetMain()

    private fun vm(free: Long = 41 * GIB, eng: MediaEngine = engine, q: Enqueuer = queue) =
        FormatSheetViewModel(eng, presets, q, freeSpace = { free }, io = dispatcher)

    @Test
    fun loadsAndSelectsBestByDefault() = runTest {
        engine.setInfoFor("https://youtu.be/abc", sampleInfo())
        val vm = vm()
        vm.load("https://youtu.be/abc")
        val s = vm.state.value
        assertFalse(s.loading)
        assertNotNull(s.info)
        assertNull(s.error)
        assertEquals(setOf("v:313"), s.selected)
        assertEquals(PresetChip.Kind.Best, s.activeChip?.kind)
        assertEquals(listOf("Best", "Audio · MP3"), s.presetChips.map { it.label })
        assertEquals("youtube.com", s.siteKey)
        assertEquals("1 item selected", s.summary)
        assertTrue(s.canDownload)
    }

    @Test
    fun multiSelectSummary() = runTest {
        engine.setInfoFor("https://youtu.be/abc", sampleInfo())
        val vm = vm()
        vm.load("https://youtu.be/abc")
        vm.toggle("v:313") // drop the Best default
        vm.toggle("v:137")
        vm.toggle("mp3")
        val s = vm.state.value
        assertEquals(setOf("v:137", "mp3"), s.selected)
        assertEquals("2 items selected", s.summary)
        assertTrue(s.sizeLine, s.sizeLine.startsWith("~324 MB"))
        assertEquals("~324 MB · 41 GB free", s.sizeLine)
        assertTrue(s.canDownload)
        assertNull(s.activeChip)
    }

    @Test
    fun downloadDisabledWhenEstimateExceedsFreeSpace() = runTest {
        engine.setInfoFor("https://youtu.be/abc", sampleInfo())
        val vm = vm(free = 100L * 1024 * 1024)
        vm.load("https://youtu.be/abc")
        vm.toggle("v:313")
        vm.toggle("v:137")
        val s = vm.state.value
        assertFalse(s.canDownload)
        assertTrue(s.sizeLine, s.sizeLine.startsWith("Not enough space"))
        assertEquals("Not enough space — needs ~296 MB, 100 MB free", s.sizeLine)
        assertEquals(emptyList<Long>(), vm.download())
        assertEquals(0, queue.calls.size)
    }

    @Test
    fun downloadEnqueuesOnePerSelection() = runTest {
        engine.setInfoFor("https://youtu.be/abc", sampleInfo())
        val vm = vm()
        vm.load("https://youtu.be/abc")
        vm.toggle("v:313")
        vm.toggle("v:137")
        vm.toggle("mp3")
        vm.setSubtitles("en")
        vm.setTrim(TrimRange(10, 70))

        val ids = vm.download()

        assertEquals(2, ids.size)
        assertEquals(2, queue.calls.size)
        assertEquals(
            listOf(Selection.Video("137", 1080, "mp4"), Selection.AudioMp3(320)),
            queue.calls.map { it.second.selection },
        )
        queue.calls.forEach { (info, req) ->
            assertEquals("https://youtu.be/abc", req.url)
            assertEquals("en", req.subtitlesLang)
            assertEquals(TrimRange(10, 70), req.trim)
            assertEquals("How the Universe Works", info.title)
        }
        // A successful download remembers the choice as the site's preset.
        assertEquals("My usual · 1080p", presets.chipsFor("youtube.com")[1].label)
    }

    @Test
    fun playlistNotQueuedUntilConfirm() = runTest {
        val url = "https://www.youtube.com/playlist?list=PL1"
        engine.setInfoFor(url, playlistInfo(url, 500))
        val vm = vm()
        vm.load(url)
        assertEquals(0, queue.calls.size)
        assertEquals(500, vm.state.value.playlist?.selected?.size)

        val ids = vm.confirmPlaylist()

        assertEquals(500, ids.size)
        assertEquals(500, queue.calls.size)
        assertEquals("https://www.youtube.com/watch?v=v1", queue.calls[0].second.url)
        assertEquals("Video 1", queue.calls[0].first.title)
        assertEquals(Selection.Best, queue.calls[0].second.selection)
    }

    @Test
    fun videoDownloadCarriesTheDecoderCapForTheFallback() = runTest {
        engine.setInfoFor("https://youtu.be/abc", sampleInfo())
        val cap = app.unchuko.engine.DeviceVideoCap(avc = 1080, vp9 = 2160)
        val vm = FormatSheetViewModel(engine, presets, queue, freeSpace = { 41 * GIB }, io = dispatcher, videoCap = { cap })
        vm.load("https://youtu.be/abc")
        vm.toggle(RowKeys.MP3)

        vm.download()

        val bySelection = queue.calls.associate { it.second.selection::class to it.second.videoCap }
        assertEquals(cap, bySelection[Selection.Video::class])
        assertNull(bySelection[Selection.AudioMp3::class])
    }

    @Test
    fun emptyYoutubeMusicArtistShowsArtistMessageNotEmptyPicker() = runTest {
        val url = "https://music.youtube.com/channel/UCeBxx7m7yrwSyvpVpKcMI8w"
        engine.setInfoFor(url, playlistInfo(url, 0))
        val vm = vm()
        vm.load(url)

        val s = vm.state.value
        assertFalse(s.loading)
        assertNull(s.playlist)
        assertEquals(DownloadErrorKind.NoMedia, s.error)
        assertEquals(ErrorCopy.EMPTY_ARTIST_BODY, s.errorBody)
    }

    @Test
    fun emptyPlaylistShowsEmptyOrPrivate() = runTest {
        val url = "https://www.youtube.com/playlist?list=PLempty"
        engine.setInfoFor(url, playlistInfo(url, 0))
        val vm = vm()
        vm.load(url)

        assertEquals(DownloadErrorKind.NoMedia, vm.state.value.error)
        assertEquals(ErrorCopy.EMPTY_PLAYLIST_BODY, vm.state.value.errorBody)
    }

    @Test
    fun playlistEntryThumbnailReachesTheQueuedTask() = runTest {
        val url = "https://music.youtube.com/playlist?list=OLAK5uy_x"
        val entry = app.unchuko.engine.model.PlaylistEntry(
            url = "https://music.youtube.com/watch?v=lnQGJGRoUUY", title = "Song", durationSec = 200,
            id = "lnQGJGRoUUY", thumbnailUrl = "https://i.ytimg.com/vi/lnQGJGRoUUY/hqdefault.jpg", uploader = "Artist - Topic",
        )
        engine.setInfoFor(url, playlistInfo(url, 0).copy(entries = listOf(entry)))
        val vm = vm()
        vm.load(url)

        vm.confirmPlaylist()

        val queued = queue.calls.single().first
        assertEquals("https://i.ytimg.com/vi/lnQGJGRoUUY/hqdefault.jpg", queued.thumbnailUrl)
        // id/uploader are set on the MediaInfo too, but DownloadTask has no field for them, so they aren't stored.
    }

    @Test
    fun extractsUrlFromSurroundingText() = runTest {
        engine.setInfoFor("https://youtu.be/abc", sampleInfo())
        val vm = vm()
        vm.load("Check this out https://youtu.be/abc 🔥")
        assertEquals("https://youtu.be/abc", engine.fetchInfoCalls.single().url)
        assertNotNull(vm.state.value.info)
    }

    @Test
    fun savedPresetIsDefaultSelection() = runTest {
        presets.remember("youtube.com", Selection.Video("137", 1080, "mp4"), "de")
        engine.setInfoFor("https://youtu.be/abc", sampleInfo())
        val vm = vm()
        vm.load("https://youtu.be/abc")
        val s = vm.state.value
        assertEquals(setOf("v:137"), s.selected)
        assertEquals(PresetChip.Kind.MyUsual, s.activeChip?.kind)
        assertEquals("de", s.subtitlesLang)
        assertEquals(listOf("Best", "My usual · 1080p", "Audio · MP3"), s.presetChips.map { it.label })
    }

    @Test
    fun fetchFailureShowsErrorKind() = runTest {
        val failing = object : MediaEngine by engine {
            override suspend fun fetchInfo(url: String, cookiesPath: String?): MediaInfo =
                throw EngineFailure(DownloadErrorKind.NeedsLogin, "login required")
        }
        val vm = vm(eng = failing)
        vm.load("https://www.instagram.com/p/xyz/")
        val s = vm.state.value
        assertFalse(s.loading)
        assertEquals(DownloadErrorKind.NeedsLogin, s.error)
        assertEquals("instagram.com", s.siteKey)
        assertEquals("Instagram", s.siteName)
    }

    @Test
    fun stillNeedsLoginAfterSignInShowsHintNoLoop() = runTest {
        var fetches = 0
        val failing = object : MediaEngine by engine {
            override suspend fun fetchInfo(url: String, cookiesPath: String?): MediaInfo {
                fetches++
                throw EngineFailure(DownloadErrorKind.NeedsLogin, "login required")
            }
        }
        // A plain share: the normal sign-in body.
        val first = vm(eng = failing)
        first.load("https://www.facebook.com/x/videos/1")
        assertEquals(DownloadErrorKind.NeedsLogin, first.state.value.error)
        assertNull(first.state.value.errorBody)

        // Reopened after signing in, still NeedsLogin: same sign-in state with the "may not have access" line.
        val after = vm(eng = failing)
        after.load("https://www.facebook.com/x/videos/1", afterSignIn = true)
        val s = after.state.value
        assertEquals(DownloadErrorKind.NeedsLogin, s.error)
        assertEquals(ErrorCopy.STILL_NEEDS_SIGN_IN, s.errorBody)
        assertEquals("facebook.com", s.siteKey)
        // One fetch each; nothing re-fetches or redirects on its own.
        assertEquals(2, fetches)
        after.load("https://www.facebook.com/x/videos/1", afterSignIn = true)
        assertEquals(2, fetches)
        // "Try again" keeps the hint for this sheet.
        after.retry()
        assertEquals(ErrorCopy.STILL_NEEDS_SIGN_IN, after.state.value.errorBody)
    }

    @Test
    fun otherFailureAfterSignInKeepsItsOwnCopy() = runTest {
        val failing = object : MediaEngine by engine {
            override suspend fun fetchInfo(url: String, cookiesPath: String?): MediaInfo =
                throw EngineFailure(DownloadErrorKind.Network, "timed out")
        }
        val vm = vm(eng = failing)
        vm.load("https://www.facebook.com/x/videos/1", afterSignIn = true)
        assertEquals(DownloadErrorKind.Network, vm.state.value.error)
        assertNull(vm.state.value.errorBody)
    }

    @Test
    fun urlSurvivesRecreationWithoutDoubleFetch() = runTest {
        // Rotation keeps the ViewModel; the recreated ShareActivity calls load() again with the same intent text.
        var fetches = 0
        val counting = object : MediaEngine by engine {
            override suspend fun fetchInfo(url: String, cookiesPath: String?): MediaInfo {
                fetches++
                return sampleInfo(url)
            }
        }
        val vm = vm(eng = counting)
        vm.load("https://youtu.be/abc", afterSignIn = true)
        vm.load("https://youtu.be/abc", afterSignIn = true)
        assertEquals(1, fetches)
        assertEquals("https://youtu.be/abc", vm.state.value.info?.url)
        assertTrue(queue.calls.isEmpty())
    }

    @Test
    fun fetchFailureStoresRedactedDetailAndClearsItOnRetry() = runTest {
        var fail = true
        val flaky = object : MediaEngine by engine {
            override suspend fun fetchInfo(url: String, cookiesPath: String?): MediaInfo {
                if (fail) throw EngineFailure(
                    DownloadErrorKind.NeedsLogin,
                    "ERROR: [instagram] xyz: login required https://cdn.example.com/v.mp4?sig=abc123&x=1",
                )
                return sampleInfo(url)
            }
        }
        val vm = vm(eng = flaky)
        vm.load("https://www.instagram.com/p/xyz/")
        val detail = checkNotNull(vm.state.value.errorDetail)
        assertEquals("Sent saved sign-in: no", detail.lines().first())
        assertTrue("login required" in detail)
        assertFalse("abc123" in detail)

        fail = false
        vm.retry()
        assertNull(vm.state.value.error)
        assertNull(vm.state.value.errorDetail)
    }

    @Test
    fun fetchFailureDetailSaysSavedSignInWasSent() = runTest {
        val dir = kotlin.io.path.createTempDirectory("sheet-cookies").toFile()
        try {
            val vault = app.unchuko.data.vault.CookieVault(java.io.File(dir, "vault"), app.unchuko.download.TestKeyProvider())
            vault.put("instagram.com", ".instagram.com\tTRUE\t/\tTRUE\t0\tsessionid\tsecretvalue")
            val failing = object : MediaEngine by engine {
                override suspend fun fetchInfo(url: String, cookiesPath: String?): MediaInfo =
                    throw EngineFailure(DownloadErrorKind.NeedsLogin, "login required")
            }
            val vm = FormatSheetViewModel(
                failing, presets, queue, freeSpace = { 41 * GIB },
                cookies = CookieSource(vault, java.io.File(dir, "tmp").apply { mkdirs() }), io = dispatcher,
            )
            vm.load("https://www.instagram.com/p/xyz/")
            val detail = checkNotNull(vm.state.value.errorDetail)
            assertEquals("Sent saved sign-in: yes\nlogin required", detail)
            assertFalse("secretvalue" in detail)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun nonEngineFetchFailureHasTypeInDetailAndUpdateRetryClearsIt() = runTest {
        var fail = true
        val flaky = object : MediaEngine by engine {
            override suspend fun fetchInfo(url: String, cookiesPath: String?): MediaInfo {
                if (fail) throw IllegalStateException("boom")
                return sampleInfo(url)
            }
        }
        val vm = FormatSheetViewModel(flaky, presets, queue, freeSpace = { 41 * GIB }, updateEngine = { fail = false }, io = dispatcher)
        vm.load("https://youtu.be/abc")
        assertEquals(DownloadErrorKind.Unknown, vm.state.value.error)
        assertEquals("Sent saved sign-in: no\nIllegalStateException: boom", vm.state.value.errorDetail)

        vm.updateAndRetry()
        assertNull(vm.state.value.errorDetail)
        assertNotNull(vm.state.value.info)
    }

    @Test
    fun errorsWithoutAFetchFailureHaveNoDetail() = runTest {
        val vm = vm()
        vm.load("no link here")
        assertNull(vm.state.value.errorDetail)
    }

    @Test
    fun textWithoutUrlIsUnsupported() = runTest {
        val vm = vm()
        vm.load("no link here")
        assertEquals(DownloadErrorKind.Unsupported, vm.state.value.error)
        assertEquals(0, engine.fetchInfoCalls.size)
    }

    @Test
    fun playlistIgnoresConcreteFormatIdFromPreset() = runTest {
        presets.remember("youtube.com", Selection.Video("137", 1080, "mp4"), null)
        val url = "https://www.youtube.com/playlist?list=PL1"
        engine.setInfoFor(url, playlistInfo(url, 5))
        val vm = vm()
        vm.load(url)
        assertEquals(PresetChip.Kind.MyUsual, vm.state.value.activeChip?.kind)

        vm.confirmPlaylist()

        assertEquals(5, queue.calls.size)
        queue.calls.forEach { assertEquals(Selection.Best, it.second.selection) }
    }

    @Test
    fun playlistEntriesCarryOnlyTheirOwnUploader() = runTest {
        val url = "https://music.youtube.com/playlist?list=OLAK1"
        val base = playlistInfo(url, 2)
        val info = base.copy(
            uploader = "Playlist Owner",
            entries = listOf(base.entries[0].copy(uploader = "Featured Artist"), base.entries[1].copy(uploader = null)),
        )
        engine.setInfoFor(url, info)
        val vm = vm()
        vm.load(url)
        vm.confirmPlaylist()
        assertEquals(listOf("Featured Artist", null), queue.calls.map { it.first.uploader })
    }

    @Test
    fun playlistAudioPresetBecomesMp3() = runTest {
        presets.remember("youtube.com", Selection.Audio("251", "webm"), null)
        val url = "https://www.youtube.com/playlist?list=PL1"
        engine.setInfoFor(url, playlistInfo(url, 3))
        val vm = vm()
        vm.load(url)
        vm.confirmPlaylist()
        queue.calls.forEach { assertEquals(Selection.AudioMp3(320), it.second.selection) }
    }

    @Test
    fun networkErrorOffersTryAgain() = runTest {
        var failures = 1
        val flaky = object : MediaEngine by engine {
            override suspend fun fetchInfo(url: String, cookiesPath: String?): MediaInfo {
                if (failures-- > 0) throw EngineFailure(DownloadErrorKind.Network, "timed out")
                return sampleInfo(url)
            }
        }
        val vm = vm(eng = flaky)
        vm.load("https://youtu.be/abc")
        val s = vm.state.value
        assertEquals(DownloadErrorKind.Network, s.error)
        assertEquals("Couldn't reach YouTube", ErrorCopy.sheetTitle(s.error!!, s.siteName))
        assertEquals("Try again", ErrorCopy.sheetPrimary(s.error!!, s.siteName))
        assertEquals("Something went wrong", ErrorCopy.sheetTitle(DownloadErrorKind.Unknown, "YouTube"))
        assertEquals("Try again", ErrorCopy.sheetPrimary(DownloadErrorKind.Unknown, "YouTube"))
        assertEquals("Not available in your region", ErrorCopy.sheetTitle(DownloadErrorKind.GeoBlocked, "YouTube"))
        assertNull(ErrorCopy.sheetPrimary(DownloadErrorKind.GeoBlocked, "YouTube"))
        // Queue-row copy is unchanged.
        assertEquals("Connection lost — will retry", ErrorCopy.statusLine(DownloadErrorKind.Network, "YouTube"))

        vm.retry()

        assertNull(vm.state.value.error)
        assertNotNull(vm.state.value.info)
    }

    @Test
    fun enqueueFailureShowsErrorNotCrash() = runTest {
        engine.setInfoFor("https://youtu.be/abc", sampleInfo())
        val broken = object : Enqueuer {
            override suspend fun enqueue(info: MediaInfo, request: DownloadRequest): Long = throw IllegalStateException("db closed")
        }
        val vm = vm(q = broken)
        vm.load("https://youtu.be/abc")

        val ids = vm.download()

        assertEquals(emptyList<Long>(), ids)
        assertEquals(DownloadErrorKind.Unknown, vm.state.value.error)
        assertFalse(vm.state.value.submitting)

        val url = "https://www.youtube.com/playlist?list=PL1"
        engine.setInfoFor(url, playlistInfo(url, 3))
        val pvm = vm(q = broken)
        pvm.load(url)
        assertEquals(emptyList<Long>(), pvm.confirmPlaylist())
        assertEquals(DownloadErrorKind.Unknown, pvm.state.value.error)
    }

    @Test
    fun fetchWaitsForEngineInit() = runTest {
        engine.setInfoFor("https://youtu.be/abc", sampleInfo())
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        val gated = object : MediaEngine by engine {
            override suspend fun init() { gate.await() }
        }
        val gvm = FormatSheetViewModel(
            gated, presets, queue, freeSpace = { 41 * GIB },
            engineInit = app.unchuko.download.EngineInitializer(gated), io = dispatcher,
        )
        gvm.load("https://youtu.be/abc")
        assertTrue(gvm.state.value.loading)
        assertTrue(engine.fetchInfoCalls.isEmpty())
        gate.complete(Unit)
        assertEquals(1, engine.fetchInfoCalls.size)
        assertFalse(gvm.state.value.loading)
        assertNotNull(gvm.state.value.info)
    }

    @Test
    fun fetchDoesNotWaitForFfmpeg() = runTest {
        engine.setInfoFor("https://youtu.be/abc", sampleInfo())
        val ffmpegGate = kotlinx.coroutines.CompletableDeferred<Unit>()
        val gated = object : MediaEngine by engine {
            override suspend fun initFfmpeg() { ffmpegGate.await() }
        }
        val gvm = FormatSheetViewModel(
            gated, presets, queue, freeSpace = { 41 * GIB },
            engineInit = app.unchuko.download.EngineInitializer(gated), io = dispatcher,
        )
        gvm.load("https://youtu.be/abc")
        assertEquals(1, engine.fetchInfoCalls.size)
        assertNotNull(gvm.state.value.info)
        assertFalse(ffmpegGate.isCompleted)
    }

    @Test
    fun drmHostIsRejectedWithoutRunningTheEngine() = runTest {
        val vm = vm()
        vm.load("Listen on Spotify: https://open.spotify.com/track/3ozViqdm0ifg6K11IFujNS?si=abc")
        val s = vm.state.value
        assertFalse(s.loading)
        assertEquals(DownloadErrorKind.DrmProtected, s.error)
        assertEquals("Spotify", s.siteName)
        assertTrue(engine.fetchInfoCalls.isEmpty())
        assertEquals("Spotify is DRM-protected", ErrorCopy.sheetTitle(s.error!!, s.siteName, s.siteKey))
        assertEquals("Close", ErrorCopy.sheetPrimary(s.error!!, s.siteName))
    }

    @Test
    fun netflixTitlePageStopsBeforeTheTrailerPlaylist() = runTest {
        val vm = vm()
        vm.load("https://www.netflix.com/title/80057281")
        assertEquals(DownloadErrorKind.DrmProtected, vm.state.value.error)
        assertEquals("Netflix", vm.state.value.siteName)
        assertTrue(engine.fetchInfoCalls.isEmpty())
    }

    @Test
    fun drmFromYtDlpOnOtherSitesShowsDrmSheet() = runTest {
        val failing = object : MediaEngine by engine {
            override suspend fun fetchInfo(url: String, cookiesPath: String?): MediaInfo =
                throw EngineFailure(DownloadErrorKind.DrmProtected, "ERROR: [youtube] abc: This video is DRM protected")
        }
        val vm = vm(eng = failing)
        vm.load("https://www.youtube.com/watch?v=abc")
        assertEquals(DownloadErrorKind.DrmProtected, vm.state.value.error)
        assertEquals("This is DRM-protected", ErrorCopy.sheetTitle(DownloadErrorKind.DrmProtected, "YouTube", "youtube.com"))
    }
}
