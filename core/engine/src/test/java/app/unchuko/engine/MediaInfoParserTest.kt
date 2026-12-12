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
    fun shortsAndListingEntriesFallback() {
        val json = """{"_type":"playlist","id":"UCx","title":"Shorts","extractor_key":"YoutubeTab",
            "webpage_url":"https://www.youtube.com/@x/shorts","entries":[
              {"_type":"url","url":"https://www.youtube.com/shorts/abcdefghijk","title":"S"},
              {"_type":"url","ie_key":"YoutubeTab","id":"PLabcdefghi","url":"https://www.youtube.com/playlist?list=PLabcdefghi","title":"L"},
              {"_type":"url","ie_key":"YoutubeTab","id":"abcdefghijk","url":"https://www.youtube.com/channel/abcdefghijk","title":"C"}
            ]}"""
        val e = MediaInfoParser.parse(json).entries

        assertEquals("abcdefghijk", e[0].id)
        assertEquals("https://i.ytimg.com/vi/abcdefghijk/hqdefault.jpg", e[0].thumbnailUrl)
        // Playlist / channel listings with an 11-char id are not videos: no ytimg guess.
        assertNull(e[1].thumbnailUrl)
        assertNull(e[2].thumbnailUrl)
    }

    @Test
    fun oddThumbnailAndEntryShapesDontThrow() {
        val json = """{"_type":"playlist","id":"p","title":"P","webpage_url":"https://example.com/p","thumbnails":null,
            "entries":[
              {"url":"https://example.com/v/1","title":"Null thumbs","thumbnails":null,"thumbnail":null},
              {"title":"No url","thumbnails":[{"url":null},{"url":""},{"url":"https://example.com/only.jpg"}]},
              {"url":"https://example.com/v/3","title":"String widths","thumbnails":[
                {"url":"https://example.com/w320.jpg","width":"320"},{"url":"https://example.com/w640.jpg","width":640.0},
                {"url":"https://example.com/w1280.jpg","width":"1280"},{"url":"https://example.com/wx.jpg","width":"wide"}]},
              null,
              "not an object"
            ]}"""
        val info = MediaInfoParser.parse(json)

        assertEquals(3, info.entries.size)
        assertNull(info.entries[0].thumbnailUrl)
        assertEquals("", info.entries[1].url)
        assertEquals("", info.entries[1].id)
        assertEquals("https://example.com/only.jpg", info.entries[1].thumbnailUrl)
        assertEquals("https://example.com/w640.jpg", info.entries[2].thumbnailUrl)
        assertEquals("https://example.com/only.jpg", info.thumbnailUrl)
    }

    @Test
    fun nullEntriesIsAnEmptyPlaylist() {
        val json = """{"_type":"playlist","id":"p","title":"P","webpage_url":"https://example.com/p","entries":null}"""
        val info = MediaInfoParser.parse(json)

        assertTrue(info.isPlaylist)
        assertEquals(0, info.entries.size)
        assertNull(info.thumbnailUrl)
    }

    /** Real shape (M4): yt-dlp redirects a YT Music artist to /videos and returns a playlist with no entries. */
    @Test
    fun youtubeMusicArtistComesBackAsEmptyPlaylist() {
        val info = MediaInfoParser.parse(loadFixture("ytmusic_artist_empty.json"))

        assertTrue(info.isPlaylist)
        assertEquals(0, info.entries.size)
        assertNull(info.thumbnailUrl)
        assertEquals("Example Artist - Topic", info.uploader)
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

    /** Real JioSaavn song shape: vcodec "none", no acodec key. A missing acodec is unknown, not absent. */
    @Test
    fun audioFormatsWithoutAcodecAreKept() {
        val info = MediaInfoParser.parse(loadFixture("jiosaavn_song.json"))

        assertEquals(listOf("320", "128"), info.audioFormats.map { it.formatId })
        assertTrue(info.videoFormats.isEmpty())
        assertEquals("M4A", info.audioFormats.first().codec)
        assertTrue(info.audioFormats.none { it.codec == "none" })
        assertEquals("m4a", info.audioFormats.first().ext)
    }

    @Test
    fun formatWithVideoExtNoneAndNoCodecsIsAudio() {
        val json = """{"_type":"video","id":"a","title":"A","webpage_url":"https://example.com/a","duration":10,
            "formats":[{"format_id":"x","ext":"mp3","video_ext":"none","abr":96}]}"""
        val info = MediaInfoParser.parse(json)
        assertEquals(listOf("x"), info.audioFormats.map { it.formatId })
        assertEquals("MP3", info.audioFormats.single().codec)
    }

    /** Missing vcodec with a known acodec is audio-only, as before this branch (vcodec missing meant "none"). */
    @Test
    fun missingVcodecWithKnownAcodecIsAudio() {
        val json = """{"_type":"video","id":"a","title":"A","webpage_url":"https://example.com/a","duration":10,
            "formats":[{"format_id":"m","ext":"mp3","acodec":"mp3","video_ext":"mp3","abr":128},
                       {"format_id":"o","ext":"webm","vcodec":null,"acodec":"opus","abr":160}]}"""
        val info = MediaInfoParser.parse(json)
        assertEquals(listOf("o", "m"), info.audioFormats.map { it.formatId })
        assertEquals(listOf("Opus", "mp3"), info.audioFormats.map { it.codec })
        assertTrue(info.videoFormats.isEmpty())
    }

    /** Both codecs missing: unknown. An audio-only extension is kept as audio; anything else needs a height. */
    @Test
    fun bothCodecsMissingIsUnknown() {
        val json = """{"_type":"video","id":"a","title":"A","webpage_url":"https://example.com/a","duration":10,
            "formats":[{"format_id":"a","ext":"m4a","abr":128},
                       {"format_id":"v","ext":"mp4"}]}"""
        val info = MediaInfoParser.parse(json)
        assertEquals(listOf("a"), info.audioFormats.map { it.formatId })
        assertTrue(info.videoFormats.isEmpty())
    }

    @Test
    fun instagramFixturesUnchanged() {
        val nulls = MediaInfoParser.parse(loadFixture("ig_reel_nulls.json"))
        assertEquals(listOf("dash-1707195894354463a"), nulls.audioFormats.map { it.formatId })
        assertEquals(listOf(1350, 900, 450), nulls.videoFormats.map { it.height })
        val reel = MediaInfoParser.parse(loadFixture("ig_reel.json"))
        assertTrue(reel.videoFormats.isNotEmpty())
    }

    @Test
    fun explicitNoneCodecsAreStillDropped() {
        val json = """{"_type":"video","id":"a","title":"A","webpage_url":"https://example.com/a",
            "formats":[{"format_id":"sb","ext":"mp4","vcodec":"none","acodec":"none"}]}"""
        val info = MediaInfoParser.parse(json)
        assertTrue(info.audioFormats.isEmpty())
        assertTrue(info.videoFormats.isEmpty())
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
