package app.unchuko.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import org.junit.Test
import org.junit.Assert.*

class YtDlpArgsTest {
    @Test
    fun videoSelectionMergesBestAudio() {
        val req = DownloadRequest(
            url = "https://youtu.be/test",
            selection = Selection.Video(formatId = "299", height = 1080, ext = "mp4"),
            outputDir = "/tmp/out",
            cacheDir = "/tmp/cache"
        )
        val args = YtDlpArgs.build(req)

        assertTrue(args.contains("-f"))
        val fIndex = args.indexOf("-f")
        val formatSpec = args[fIndex + 1]
        assertTrue(formatSpec.contains("299"))
        assertTrue(formatSpec.contains("bestaudio"))
        assertTrue(args.contains("--merge-output-format"))
        assertTrue(args.contains("mp4"))
    }

    @Test
    fun videoSelectionRemuxesToPlayableContainer() {
        val req = DownloadRequest(
            url = "https://youtu.be/test",
            selection = Selection.Video(formatId = "299", height = 1080, ext = "mp4"),
            outputDir = "/tmp/out",
            cacheDir = "/tmp/cache"
        )
        val args = YtDlpArgs.build(req)

        assertTrue(args.contains("--remux-video"))
        val remuxIndex = args.indexOf("--remux-video")
        val remuxSpec = args[remuxIndex + 1]
        assertEquals("avi>mkv", remuxSpec)
    }

    @Test
    fun bestSelectionRemuxesToPlayableContainer() {
        val req = DownloadRequest(
            url = "https://youtu.be/test",
            selection = Selection.Best,
            outputDir = "/tmp/out",
            cacheDir = "/tmp/cache"
        )
        val args = YtDlpArgs.build(req)

        assertTrue(args.contains("--remux-video"))
        val remuxIndex = args.indexOf("--remux-video")
        assertEquals("avi>mkv", args[remuxIndex + 1])
    }

    @Test
    fun mp3ExtractsAndTags() {
        val req = DownloadRequest(
            url = "https://youtu.be/test",
            selection = Selection.AudioMp3(bitrateKbps = 320),
            outputDir = "/tmp/out",
            cacheDir = "/tmp/cache"
        )
        val args = YtDlpArgs.build(req)

        assertTrue(args.contains("-x"))
        assertTrue(args.contains("--audio-format"))
        assertTrue(args.contains("mp3"))
        assertTrue(args.contains("--audio-quality"))
        assertTrue(args.contains("320K"))
        assertTrue(args.contains("--embed-thumbnail"))
        // Audio selections should not remux
        assertFalse(args.contains("--remux-video"))
    }

    @Test
    fun audioSelectionDoesNotRemux() {
        val req = DownloadRequest(
            url = "https://youtu.be/test",
            selection = Selection.Audio(formatId = "140", ext = "m4a"),
            outputDir = "/tmp/out",
            cacheDir = "/tmp/cache"
        )
        val args = YtDlpArgs.build(req)

        assertFalse(args.contains("--remux-video"))
    }

    @Test
    fun trimAddsSections() {
        val req = DownloadRequest(
            url = "https://youtu.be/test",
            selection = Selection.Best,
            trim = TrimRange(startSec = 80, endSec = 165),
            outputDir = "/tmp/out",
            cacheDir = "/tmp/cache"
        )
        val args = YtDlpArgs.build(req)

        assertTrue(args.contains("--download-sections"))
        val sectIndex = args.indexOf("--download-sections")
        assertEquals("*80-165", args[sectIndex + 1])
        assertTrue(args.contains("--force-keyframes-at-cuts"))
    }

    @Test
    fun subtitlesOnlyForVideo() {
        val mp3Req = DownloadRequest(
            url = "https://youtu.be/test",
            selection = Selection.AudioMp3(320),
            subtitlesLang = "en",
            outputDir = "/tmp/out",
            cacheDir = "/tmp/cache"
        )
        val mp3Args = YtDlpArgs.build(mp3Req)
        assertFalse(mp3Args.contains("--write-subs"))

        val videoReq = DownloadRequest(
            url = "https://youtu.be/test",
            selection = Selection.Best,
            subtitlesLang = "en",
            outputDir = "/tmp/out",
            cacheDir = "/tmp/cache"
        )
        val videoArgs = YtDlpArgs.build(videoReq)
        assertTrue(videoArgs.contains("--write-subs"))
        assertTrue(videoArgs.contains("--sub-langs"))
        assertTrue(videoArgs.contains("en"))
        assertTrue(videoArgs.contains("--convert-subs"))
        assertTrue(videoArgs.contains("vtt"))
        // Ruling R24: the HTML player reads VTT sidecars; nothing is embedded.
        assertFalse(videoArgs.contains("--embed-subs"))
    }

    @Test
    fun outputTemplateIsSafeAndUnique() {
        val req = DownloadRequest(
            url = "https://youtu.be/test",
            selection = Selection.Best,
            outputDir = "/tmp/out",
            cacheDir = "/tmp/cache"
        )
        val args = YtDlpArgs.build(req)

        assertTrue(args.contains("--windows-filenames"))
        assertTrue(args.contains("-o"))
        val oIndex = args.indexOf("-o")
        val template = args[oIndex + 1]
        assertTrue(template.contains("%(title).150B"))
        assertTrue(template.contains("[%(id)s]"))
    }

    @Test
    fun urlIsLast() {
        val req = DownloadRequest(
            url = "https://youtu.be/test123",
            selection = Selection.Best,
            outputDir = "/tmp/out",
            cacheDir = "/tmp/cache"
        )
        val args = YtDlpArgs.build(req)

        assertEquals("https://youtu.be/test123", args.last())
    }

    @Test
    fun requestRoundTripsThroughJson() {
        val requests = listOf(
            DownloadRequest(
                url = "https://youtu.be/a",
                selection = Selection.Best,
                outputDir = "/tmp",
                cacheDir = "/tmp/cache"
            ),
            DownloadRequest(
                url = "https://youtu.be/b",
                selection = Selection.Video("299", 1080, "mp4"),
                outputDir = "/tmp",
                cacheDir = "/tmp/cache"
            ),
            DownloadRequest(
                url = "https://youtu.be/c",
                selection = Selection.Audio("140", "m4a"),
                outputDir = "/tmp",
                cacheDir = "/tmp/cache"
            ),
            DownloadRequest(
                url = "https://youtu.be/d",
                selection = Selection.AudioMp3(320),
                outputDir = "/tmp",
                cacheDir = "/tmp/cache"
            )
        )

        requests.forEach { req ->
            val json = Json.encodeToString(req)
            val decoded = Json.decodeFromString<DownloadRequest>(json)
            assertEquals(req, decoded)
        }
    }

    @Test
    fun fetchArgsYoutubeUrlContainsPlayerSkip() {
        val args = YtDlpArgs.fetchArgs(
            url = "https://www.youtube.com/watch?v=test",
            cookiesPath = null,
            cacheDir = "/tmp/cache",
            fastYoutube = true
        )

        assertTrue(args.contains("--extractor-args"))
        val index = args.indexOf("--extractor-args")
        assertEquals("youtube:player_skip=js", args[index + 1])
    }

    @Test
    fun fetchArgsYoutubeShortUrlContainsPlayerSkip() {
        val args = YtDlpArgs.fetchArgs(
            url = "https://youtu.be/test123",
            cookiesPath = null,
            cacheDir = "/tmp/cache",
            fastYoutube = true
        )

        assertTrue(args.contains("--extractor-args"))
        val index = args.indexOf("--extractor-args")
        assertEquals("youtube:player_skip=js", args[index + 1])
    }

    @Test
    fun fetchArgsMusicYoutubeContainsPlayerSkip() {
        val args = YtDlpArgs.fetchArgs(
            url = "https://music.youtube.com/watch?v=test",
            cookiesPath = null,
            cacheDir = "/tmp/cache",
            fastYoutube = true
        )

        assertTrue(args.contains("--extractor-args"))
        val index = args.indexOf("--extractor-args")
        assertEquals("youtube:player_skip=js", args[index + 1])
    }

    @Test
    fun fetchArgsYoutubeNoCookieContainsPlayerSkip() {
        val args = YtDlpArgs.fetchArgs(
            url = "https://www.youtube-nocookie.com/embed/test",
            cookiesPath = null,
            cacheDir = "/tmp/cache",
            fastYoutube = true
        )

        assertTrue(args.contains("--extractor-args"))
        val index = args.indexOf("--extractor-args")
        assertEquals("youtube:player_skip=js", args[index + 1])
    }

    @Test
    fun fetchArgsNonYoutubeUrlNoPlayerSkip() {
        val vimeoArgs = YtDlpArgs.fetchArgs(
            url = "https://vimeo.com/123456",
            cookiesPath = null,
            cacheDir = "/tmp/cache",
            fastYoutube = true
        )
        assertFalse(vimeoArgs.contains("--extractor-args"))

        val instagramArgs = YtDlpArgs.fetchArgs(
            url = "https://www.instagram.com/p/test/",
            cookiesPath = null,
            cacheDir = "/tmp/cache",
            fastYoutube = true
        )
        assertFalse(instagramArgs.contains("--extractor-args"))
    }

    @Test
    fun fetchArgsContainsCacheDir() {
        val args = YtDlpArgs.fetchArgs(
            url = "https://youtube.com/watch?v=test",
            cookiesPath = null,
            cacheDir = "/data/app/cache",
            fastYoutube = true
        )

        assertTrue(args.contains("--cache-dir"))
        val index = args.indexOf("--cache-dir")
        assertEquals("/data/app/cache/yt-dlp", args[index + 1])
    }

    @Test
    fun fetchArgsWithCookies() {
        val args = YtDlpArgs.fetchArgs(
            url = "https://youtube.com/watch?v=test",
            cookiesPath = "/data/cookies.txt",
            cacheDir = "/tmp/cache",
            fastYoutube = true
        )

        assertTrue(args.contains("--cookies"))
        val index = args.indexOf("--cookies")
        assertEquals("/data/cookies.txt", args[index + 1])
    }

    @Test
    fun downloadArgsContainsCacheDir() {
        val req = DownloadRequest(
            url = "https://youtu.be/test",
            selection = Selection.Best,
            outputDir = "/tmp/out",
            cacheDir = "/data/cache"
        )
        val args = YtDlpArgs.build(req)

        assertTrue(args.contains("--cache-dir"))
        val index = args.indexOf("--cache-dir")
        assertEquals("/data/cache/yt-dlp", args[index + 1])
    }

    @Test
    fun downloadArgsWithNullCacheDirOmitsCacheArg() {
        val req = DownloadRequest(
            url = "https://youtu.be/test",
            selection = Selection.Best,
            outputDir = "/tmp/out",
            cacheDir = null
        )
        val args = YtDlpArgs.build(req)

        assertFalse(args.contains("--cache-dir"))
    }

    @Test
    fun backwardCompatibilityDeserializeWithoutCacheDir() {
        // JSON from pre-cacheDir version (no cacheDir field)
        val oldJson = """{"url":"https://youtu.be/test","selection":{"type":"best"},"outputDir":"/tmp"}"""

        val decoded = Json.decodeFromString<DownloadRequest>(oldJson)

        assertEquals("https://youtu.be/test", decoded.url)
        assertEquals(Selection.Best, decoded.selection)
        assertEquals("/tmp", decoded.outputDir)
        assertNull(decoded.cacheDir)
    }

    @Test
    fun shouldRetryFullOnExtractorOutdated() {
        val result = Result.failure<app.unchuko.engine.model.MediaInfo>(
            EngineFailure(DownloadErrorKind.ExtractorOutdated, "unable to extract")
        )
        assertTrue(YtDlpArgs.shouldRetryFull(result))
    }

    @Test
    fun shouldRetryFullOnUnknownError() {
        val result = Result.failure<app.unchuko.engine.model.MediaInfo>(
            EngineFailure(DownloadErrorKind.Unknown, "some error")
        )
        assertTrue(YtDlpArgs.shouldRetryFull(result))
    }

    @Test
    fun shouldNotRetryFullOnNeedsLogin() {
        val result = Result.failure<app.unchuko.engine.model.MediaInfo>(
            EngineFailure(DownloadErrorKind.NeedsLogin, "login required")
        )
        assertFalse(YtDlpArgs.shouldRetryFull(result))
    }

    @Test
    fun shouldNotRetryFullOnGeoBlocked() {
        val result = Result.failure<app.unchuko.engine.model.MediaInfo>(
            EngineFailure(DownloadErrorKind.GeoBlocked, "not available in your country")
        )
        assertFalse(YtDlpArgs.shouldRetryFull(result))
    }

    @Test
    fun shouldNotRetryFullOnUnsupported() {
        val result = Result.failure<app.unchuko.engine.model.MediaInfo>(
            EngineFailure(DownloadErrorKind.Unsupported, "unsupported url")
        )
        assertFalse(YtDlpArgs.shouldRetryFull(result))
    }

    @Test
    fun shouldNotRetryFullOnNetwork() {
        val result = Result.failure<app.unchuko.engine.model.MediaInfo>(
            EngineFailure(DownloadErrorKind.Network, "network is unreachable")
        )
        assertFalse(YtDlpArgs.shouldRetryFull(result))
    }

    @Test
    fun shouldNotRetryFullOnNoSpace() {
        val result = Result.failure<app.unchuko.engine.model.MediaInfo>(
            EngineFailure(DownloadErrorKind.NoSpace, "no space left on device")
        )
        assertFalse(YtDlpArgs.shouldRetryFull(result))
    }

    @Test
    fun shouldRetryFullOnNonEngineFailure() {
        val result = Result.failure<app.unchuko.engine.model.MediaInfo>(Exception("unexpected error"))
        assertTrue(YtDlpArgs.shouldRetryFull(result))
    }

    @Test
    fun shouldNotRetryFullOnCancellation() {
        val result = Result.failure<app.unchuko.engine.model.MediaInfo>(
            kotlinx.coroutines.CancellationException("user cancelled")
        )
        assertFalse(YtDlpArgs.shouldRetryFull(result))
    }

    @Test
    fun shouldRetryFullOnEmptyFormats() {
        val info = app.unchuko.engine.model.MediaInfo(
            url = "https://youtube.com/watch?v=test",
            id = "test",
            title = "Test",
            uploader = "Tester",
            site = "youtube.com",
            durationSec = 120,
            thumbnailUrl = null,
            videoFormats = emptyList(),
            audioFormats = emptyList(),
            subtitleLangs = emptyList(),
            isPlaylist = false
        )
        val result = Result.success(info)
        assertTrue(YtDlpArgs.shouldRetryFull(result))
    }

    @Test
    fun shouldNotRetryFullWithFormats() {
        val info = app.unchuko.engine.model.MediaInfo(
            url = "https://youtube.com/watch?v=test",
            id = "test",
            title = "Test",
            uploader = "Tester",
            site = "youtube.com",
            durationSec = 120,
            thumbnailUrl = null,
            videoFormats = listOf(
                app.unchuko.engine.model.VideoFormat(
                    formatId = "299",
                    height = 1080,
                    fps = 30,
                    codec = "avc1",
                    ext = "mp4",
                    hdr = false,
                    sizeBytes = 1000000,
                    sizeIsEstimate = false,
                    hasAudio = false
                )
            ),
            audioFormats = emptyList(),
            subtitleLangs = emptyList(),
            isPlaylist = false
        )
        val result = Result.success(info)
        assertFalse(YtDlpArgs.shouldRetryFull(result))
    }

    @Test
    fun shouldNotRetryFullForPlaylist() {
        val info = app.unchuko.engine.model.MediaInfo(
            url = "https://youtube.com/playlist?list=test",
            id = "test",
            title = "Test Playlist",
            uploader = "Tester",
            site = "youtube.com",
            durationSec = null,
            thumbnailUrl = null,
            videoFormats = emptyList(),
            audioFormats = emptyList(),
            subtitleLangs = emptyList(),
            isPlaylist = true,
            entries = emptyList()
        )
        val result = Result.success(info)
        assertFalse(YtDlpArgs.shouldRetryFull(result))
    }

    @Test
    fun bestWithoutCapKeepsOldFormat() {
        assertEquals("bv*+ba/b", YtDlpArgs.bestFormat(null))
        assertEquals("bv*+ba/b", YtDlpArgs.bestFormat(DeviceVideoCap()))
    }

    @Test
    fun bestCappedToDecodableCodecs() {
        // Owner's phone: VP9 up to 1440p, AVC up to 1080p, no AV1.
        assertEquals(
            "bv*[height<=1440][vcodec^=vp9]+ba/bv*[height<=1440][vcodec^=vp09]+ba/" +
                "bv*[height<=1080][vcodec^=avc1]+ba/b[height<=1440]/bv*+ba/b",
            YtDlpArgs.bestFormat(DeviceVideoCap(avc = 1080, vp9 = 1440)),
        )
    }

    @Test
    fun bestCapTiesPreferAvcThenVp9ThenAv1() {
        assertEquals(
            "bv*[height<=2160][vcodec^=avc1]+ba/bv*[height<=2160][vcodec^=vp9]+ba/bv*[height<=2160][vcodec^=vp09]+ba/" +
                "bv*[height<=2160][vcodec^=av01]+ba/b[height<=2160]/bv*+ba/b",
            YtDlpArgs.bestFormat(DeviceVideoCap(avc = 2160, vp9 = 2160, av1 = 2160)),
        )
    }

    @Test
    fun bestRequestUsesCap() {
        val req = DownloadRequest(
            url = "https://youtu.be/test", selection = Selection.Best, outputDir = "/tmp/out",
            videoCap = DeviceVideoCap(avc = 1080),
        )
        val args = YtDlpArgs.build(req)
        assertEquals("bv*[height<=1080][vcodec^=avc1]+ba/b[height<=1080]/bv*+ba/b", args[args.indexOf("-f") + 1])
    }

    @Test
    fun videoSelectionFallsBackWhenTheFetchedIdIsGone() {
        val req = DownloadRequest(
            url = "https://youtu.be/test",
            selection = Selection.Video(formatId = "299", height = 1080, ext = "mp4"),
            outputDir = "/tmp/out",
        )
        val spec = YtDlpArgs.build(req).let { it[it.indexOf("-f") + 1] }
        assertEquals(
            "299+bestaudio[ext=m4a]/299+bestaudio/299/bv*[height=1080][ext=mp4]+ba/bv*[height=1080]+ba/" +
                "b[height=1080]/bv*[height<=1080]+ba/b[height<=1080]",
            spec,
        )
    }

    @Test
    fun audioSelectionFallsBackToSameContainerThenBest() {
        val req = DownloadRequest(
            url = "https://youtu.be/test",
            selection = Selection.Audio(formatId = "140", ext = "m4a"),
            outputDir = "/tmp/out",
        )
        assertEquals("140/ba[ext=m4a]/ba", YtDlpArgs.build(req).let { it[it.indexOf("-f") + 1] })
    }

    @Test
    fun videoFallbackOnlyNamesDecodableCodecsFirst() {
        // No AV1 decoder; VP9 only up to 1080, avc1 up to 2160.
        val cap = DeviceVideoCap(avc = 2160, vp9 = 1080, av1 = null)
        val spec = YtDlpArgs.videoFormat(Selection.Video(formatId = "313", height = 2160, ext = "webm"), cap)
        assertEquals(
            "313+bestaudio[ext=m4a]/313+bestaudio/313/" +
                "bv*[height=2160][vcodec^=avc1]+ba/" +
                "bv*[height<=2160][vcodec^=avc1]+ba/bv*[height<=1080][vcodec^=vp9]+ba/bv*[height<=1080][vcodec^=vp09]+ba/" +
                "b[height<=2160]/bv*[height<=2160]+ba",
            spec,
        )
        assertFalse(spec.contains("av01"))
        // Every codec-free alternative comes after all the decodable ones.
        val alts = spec.split("/").drop(3)
        assertTrue(alts.indexOfFirst { "vcodec" !in it } > alts.indexOfLast { "vcodec" in it })
    }

    @Test
    fun videoFallbackPrefersAvcThenVp9ThenAv1AtTheSameHeight() {
        val cap = DeviceVideoCap(avc = 1080, vp9 = 1080, av1 = 1080)
        val alts = YtDlpArgs.videoFormat(Selection.Video("399", 1080, "mp4"), cap).split("/")
        assertEquals(
            listOf("bv*[height=1080][vcodec^=avc1]+ba", "bv*[height=1080][vcodec^=vp9]+ba", "bv*[height=1080][vcodec^=vp09]+ba", "bv*[height=1080][vcodec^=av01]+ba"),
            alts.subList(3, 7),
        )
    }

    @Test
    fun videoRequestPassesItsCapToTheFallback() {
        val req = DownloadRequest(
            url = "https://youtu.be/test",
            selection = Selection.Video(formatId = "299", height = 1080, ext = "mp4"),
            outputDir = "/tmp/out",
            videoCap = DeviceVideoCap(avc = 1080),
        )
        val spec = YtDlpArgs.build(req).let { it[it.indexOf("-f") + 1] }
        assertTrue(spec, spec.contains("bv*[height=1080][vcodec^=avc1]+ba"))
        assertFalse(spec, spec.contains("[ext=mp4]+ba"))
    }

    @Test
    fun shouldNotRetryFullOnDrm() {
        val result = Result.failure<app.unchuko.engine.model.MediaInfo>(
            EngineFailure(DownloadErrorKind.DrmProtected, "[DRM] known to use DRM protection")
        )
        assertFalse(YtDlpArgs.shouldRetryFull(result))
    }
}
