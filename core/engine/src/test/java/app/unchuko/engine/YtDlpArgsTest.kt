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
            outputDir = "/tmp/out"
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
            outputDir = "/tmp/out"
        )
        val args = YtDlpArgs.build(req)

        assertTrue(args.contains("--remux-video"))
        val remuxIndex = args.indexOf("--remux-video")
        val remuxSpec = args[remuxIndex + 1]
        // Verify remux fallback chain exists
        assertTrue(remuxSpec.contains("mp4"))
        assertTrue(remuxSpec.contains("mkv"))
        assertTrue(remuxSpec.contains("/"))
    }

    @Test
    fun bestSelectionRemuxesToPlayableContainer() {
        val req = DownloadRequest(
            url = "https://youtu.be/test",
            selection = Selection.Best,
            outputDir = "/tmp/out"
        )
        val args = YtDlpArgs.build(req)

        assertTrue(args.contains("--remux-video"))
    }

    @Test
    fun mp3ExtractsAndTags() {
        val req = DownloadRequest(
            url = "https://youtu.be/test",
            selection = Selection.AudioMp3(bitrateKbps = 320),
            outputDir = "/tmp/out"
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
            outputDir = "/tmp/out"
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
            outputDir = "/tmp/out"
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
            outputDir = "/tmp/out"
        )
        val mp3Args = YtDlpArgs.build(mp3Req)
        assertFalse(mp3Args.contains("--write-subs"))

        val videoReq = DownloadRequest(
            url = "https://youtu.be/test",
            selection = Selection.Best,
            subtitlesLang = "en",
            outputDir = "/tmp/out"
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
            outputDir = "/tmp/out"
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
            outputDir = "/tmp/out"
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
                outputDir = "/tmp"
            ),
            DownloadRequest(
                url = "https://youtu.be/b",
                selection = Selection.Video("299", 1080, "mp4"),
                outputDir = "/tmp"
            ),
            DownloadRequest(
                url = "https://youtu.be/c",
                selection = Selection.Audio("140", "m4a"),
                outputDir = "/tmp"
            ),
            DownloadRequest(
                url = "https://youtu.be/d",
                selection = Selection.AudioMp3(320),
                outputDir = "/tmp"
            )
        )

        requests.forEach { req ->
            val json = Json.encodeToString(req)
            val decoded = Json.decodeFromString<DownloadRequest>(json)
            assertEquals(req, decoded)
        }
    }
}
