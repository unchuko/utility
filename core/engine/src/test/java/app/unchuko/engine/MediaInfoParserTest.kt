package app.unchuko.engine

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class MediaInfoParserTest {

    private fun loadFixture(name: String): String {
        return File("src/test/resources/$name").readText()
    }

    @Test
    fun parsesYouTubeVideoRows() {
        val json = loadFixture("yt_video.json")
        val info = MediaInfoParser.parse(json)

        // Heights strictly descending, no duplicates
        val heights = info.videoFormats.map { it.height }
        assertEquals(heights, heights.sortedDescending())
        assertEquals(heights.size, heights.distinct().size)

        // The 1080p row codec is "H.264"
        val format1080 = info.videoFormats.find { it.height == 1080 }
        assertNotNull(format1080)
        assertEquals("H.264", format1080!!.codec)

        // detailLine() contains "MP4"
        assertTrue(format1080.detailLine().contains("MP4"))
    }

    @Test
    fun estimatesSizeFromBitrateWhenMissing() {
        val json = loadFixture("missing_sizes.json")
        val info = MediaInfoParser.parse(json)

        // Every row with a tbr has non-null sizeBytes and sizeIsEstimate == true
        for (format in info.videoFormats) {
            assertNotNull("Video format ${format.formatId} at ${format.height}p should have sizeBytes", format.sizeBytes)
            assertTrue("Video format ${format.formatId} should have sizeIsEstimate=true", format.sizeIsEstimate)
        }

        for (format in info.audioFormats) {
            if (format.formatId != "250") { // 250 has no tbr
                assertNotNull("Audio format ${format.formatId} should have sizeBytes", format.sizeBytes)
                assertTrue("Audio format ${format.formatId} should have sizeIsEstimate=true", format.sizeIsEstimate)
            }
        }
    }

    @Test
    fun unknownSizeShownWhenNoBitrate() {
        assertEquals("Size unknown", formatSize(null))
    }

    @Test
    fun formatsSizes() {
        assertEquals("~310 MB", formatSize(325_058_560))
        assertEquals("~1.2 GB", formatSize(1_288_490_189))
    }

    @Test
    fun parsesFlatPlaylist() {
        val json = loadFixture("playlist_flat.json")
        val info = MediaInfoParser.parse(json)

        assertTrue(info.isPlaylist)
        assertEquals(3, info.entries.size)
    }

    @Test
    fun youtubeMusicAlbumEntriesGetThumbnails() {
        val info = MediaInfoParser.parse(loadFixture("ytmusic_album_flat.json"))

        assertTrue(info.isPlaylist)
        // Album art: widest ≤ 720 (544), not the 1200 one.
        assertEquals("https://yt3.googleusercontent.com/abcAlbumArt=s544-c-k-c0x00ffffff-no-rj", info.thumbnailUrl)
        val first = info.entries[0]
        assertEquals("lnQGJGRoUUY", first.id)
        assertEquals("Daft Punk - Topic", first.uploader)
        assertEquals(275, first.durationSec)
        assertTrue(first.thumbnailUrl!!.startsWith("https://i.ytimg.com/vi/lnQGJGRoUUY/"))
        assertTrue(first.thumbnailUrl!!.contains("CNACELwB")) // the 336-wide one
        assertTrue(info.entries[1].thumbnailUrl!!.startsWith("https://i.ytimg.com/vi/5NV6Rdv1a3I/"))
    }

    @Test
    fun youtubePlaylistEntriesGetThumbnails() {
        val info = MediaInfoParser.parse(loadFixture("yt_playlist_flat.json"))

        assertEquals(2, info.entries.size)
        // Root: 336 wins over the 1920 maxres.
        assertTrue(info.thumbnailUrl!!.contains("CNACELwB"))
        assertEquals("Music", info.uploader)
        assertEquals(listOf("kJQP7kiw5Fk", "JGwWNGJdvx8"), info.entries.map { it.id })
        assertEquals(listOf("Luis Fonsi", "Ed Sheeran"), info.entries.map { it.uploader })
        info.entries.forEach { assertTrue(it.thumbnailUrl!!.startsWith("https://i.ytimg.com/vi/${it.id}/")) }
    }

    @Test
    fun youtubeEntryWithoutThumbnailsFallsBackToYtimg() {
        val json = """{"_type":"playlist","id":"PLx","title":"P","extractor_key":"YoutubeTab",
            "webpage_url":"https://www.youtube.com/playlist?list=PLx","entries":[
              {"_type":"url","ie_key":"Youtube","id":"dQw4w9WgXcQ","url":"https://www.youtube.com/watch?v=dQw4w9WgXcQ","title":"A"},
              {"_type":"url","url":"https://youtu.be/9bZkp7q19f0","title":"B"},
              {"_type":"url","ie_key":"Youtube","id":"kJQP7kiw5Fk","url":"https://www.youtube.com/watch?v=kJQP7kiw5Fk","title":"C","thumbnails":[]}
            ]}"""
        val info = MediaInfoParser.parse(json)

        assertEquals("https://i.ytimg.com/vi/dQw4w9WgXcQ/hqdefault.jpg", info.entries[0].thumbnailUrl)
        assertEquals("9bZkp7q19f0", info.entries[1].id)
        assertEquals("https://i.ytimg.com/vi/9bZkp7q19f0/hqdefault.jpg", info.entries[1].thumbnailUrl)
        assertEquals("https://i.ytimg.com/vi/kJQP7kiw5Fk/hqdefault.jpg", info.entries[2].thumbnailUrl)
        // No root thumbnails: the playlist takes the first entry's.
        assertEquals("https://i.ytimg.com/vi/dQw4w9WgXcQ/hqdefault.jpg", info.thumbnailUrl)
    }

    @Test
    fun nonYoutubeEntryWithoutThumbnailsHasNone() {
        val json = """{"_type":"playlist","id":"s","title":"S","extractor_key":"SoundcloudSet",
            "webpage_url":"https://soundcloud.com/a/sets/s","entries":[
              {"_type":"url","ie_key":"Soundcloud","id":"12345678901","url":"https://soundcloud.com/a/t","title":"T"}
            ]}"""
        val info = MediaInfoParser.parse(json)

        assertNull(info.entries[0].thumbnailUrl)
        assertNull(info.thumbnailUrl)
    }

    @Test
    fun unsizedThumbnailsPickTheLast() {
        val json = """{"_type":"playlist","id":"p","title":"P","webpage_url":"https://example.com/p","entries":[
              {"url":"https://example.com/v/1","title":"A","thumbnails":[{"url":"https://example.com/small.jpg"},{"url":"https://example.com/big.jpg"}]}
            ]}"""
        assertEquals("https://example.com/big.jpg", MediaInfoParser.parse(json).entries[0].thumbnailUrl)
    }

    @Test
    fun instagramCombinedFormatsHaveSizes() {
        val json = loadFixture("ig_reel.json")
        val info = MediaInfoParser.parse(json)

        // Every video row should have non-null sizeBytes
        for (format in info.videoFormats) {
            assertNotNull("Video format ${format.formatId} at ${format.height}p should have sizeBytes", format.sizeBytes)
        }

        // hasAudio should be true for all rows
        for (format in info.videoFormats) {
            assertTrue("Video format ${format.formatId} should have hasAudio=true", format.hasAudio)
        }
    }

    /** Real yt-dlp 2026.11 Instagram output: JSON nulls (fps, height, vcodec), fractional fps, no duration. */
    @Test
    fun toleratesJsonNullsAndFractionalNumbers() {
        val info = MediaInfoParser.parse(loadFixture("ig_reel_nulls.json"))

        assertEquals(null, info.durationSec)
        assertEquals(listOf(1350, 900, 450), info.videoFormats.map { it.height })
        assertEquals(30, info.videoFormats.first().fps)
        assertEquals(null, info.videoFormats.last().fps)
        assertEquals(listOf("dash-1707195894354463a"), info.audioFormats.map { it.formatId })
        assertEquals(emptyList<String>(), info.subtitleLangs)
    }

    @Test
    fun playlistEntryWithFractionalOrNullDuration() {
        val json = """{"_type":"playlist","id":"p","title":"P","webpage_url":"https://www.youtube.com/playlist?list=p",
            "entries":[{"url":"https://youtu.be/a","title":"A","duration":212.5},{"url":"https://youtu.be/b","title":null,"duration":null}]}"""
        val info = MediaInfoParser.parse(json)

        assertEquals(listOf(212, null), info.entries.map { it.durationSec })
        assertEquals("", info.entries[1].title)
    }

    private val twoCodecs4k = """
        {"webpage_url":"https://youtu.be/x","id":"x","title":"t","duration":10,"formats":[
          {"format_id":"313","height":2160,"width":3840,"fps":29.97,"vcodec":"vp9","acodec":"none","ext":"webm","tbr":20000},
          {"format_id":"401","height":2160,"width":3840,"fps":29.97,"vcodec":"av01.0.12M.08","acodec":"none","ext":"mp4","tbr":15000},
          {"format_id":"140","vcodec":"none","acodec":"mp4a.40.2","abr":128,"ext":"m4a","tbr":128}
        ]}
    """.trimIndent()

    @Test
    fun defaultPrefersVp9OverAv1PerHeight() {
        val f = MediaInfoParser.parse(twoCodecs4k).videoFormats.single()
        assertEquals("313", f.formatId)
        assertEquals(29.97, f.frameRate!!, 0.001)
    }

    @Test
    fun prefersDecodableCodecPerHeight() {
        // Phone decodes AV1 4K but not VP9 4K: use the AV1 variant.
        var seenFps: Double? = null
        val av1Only = VideoPlayability { codec, _, _, fps -> seenFps = fps; codec == "AV1" }
        val f = MediaInfoParser.parse(twoCodecs4k, av1Only).videoFormats.single()
        assertEquals("401", f.formatId)
        assertEquals("AV1", f.codec)
        assertEquals(29.97, seenFps!!, 0.001)
    }
}
