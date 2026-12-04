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
}
