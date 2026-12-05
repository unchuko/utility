package app.unchuko.player

import androidx.media3.common.PlaybackException
import app.unchuko.engine.model.VideoFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DecoderSupportTest {
    /** A decoder limited to [maxW]x[maxH] (landscape only, like real caps) and [maxFps]. */
    private fun caps(maxW: Int, maxH: Int, maxFps: Double = 60.0) =
        DecoderCaps { w, h, fps -> w <= maxW && h <= maxH && (fps == null || fps <= maxFps) }

    private fun video(codec: String, height: Int, fps: Int? = 30, width: Int? = null) =
        VideoFormat("x", height, fps, codec, "mp4", false, null, false, false, width)

    /** The owner's phone: hardware VP9 up to 1440p, AVC up to 1080p, no AV1 decoder. */
    private val queried = mutableListOf<String>()
    private val parrot = DecoderSupport { mime ->
        queried += mime
        when (mime) {
            DecoderSupport.VP9 -> listOf(caps(2560, 1440))
            DecoderSupport.AVC -> listOf(caps(1920, 1088))
            else -> emptyList()
        }
    }

    @Test
    fun mapsYtDlpLabelsToMimes() {
        assertEquals(DecoderSupport.AVC, DecoderSupport.mimeForCodec("H.264"))
        assertEquals(DecoderSupport.AVC, DecoderSupport.mimeForCodec("avc1.640028"))
        assertEquals(DecoderSupport.VP9, DecoderSupport.mimeForCodec("VP9"))
        assertEquals(DecoderSupport.VP9, DecoderSupport.mimeForCodec("vp09.00.51.08"))
        assertEquals(DecoderSupport.AV1, DecoderSupport.mimeForCodec("AV1"))
        assertEquals(DecoderSupport.AV1, DecoderSupport.mimeForCodec("av01.0.08M.08"))
        assertEquals(DecoderSupport.HEVC, DecoderSupport.mimeForCodec("hvc1.1.6.L120"))
        assertEquals(DecoderSupport.HEVC, DecoderSupport.mimeForCodec("HEVC"))
        assertNull(DecoderSupport.mimeForCodec("theora"))
    }

    @Test
    fun fourKVp9DoesNotPlayButLowerDoes() {
        assertFalse(parrot.canPlay(video("VP9", 2160, 24)))
        assertTrue(parrot.canPlay(video("VP9", 1440, 24)))
        assertTrue(parrot.canPlay(video("H.264", 1080)))
    }

    @Test
    fun noDecoderForMimeMeansUnplayable() {
        assertFalse(parrot.canPlay(video("AV1", 720)))
    }

    @Test
    fun unknownCodecIsNotFlagged() {
        assertTrue(parrot.canPlay(video("theora", 2160)))
    }

    @Test
    fun verticalVideoChecksBothOrientations() {
        // 1080x1920 portrait fits a 1920x1088 landscape-only decoder when rotated.
        assertTrue(parrot.canPlay(video("H.264", 1920, width = 1080)))
        assertTrue(parrot.canDecode(DecoderSupport.AVC, 1080, 1920, null))
    }

    @Test
    fun frameRateCounts() {
        val slow = DecoderSupport { listOf(caps(1920, 1080, maxFps = 30.0)) }
        assertTrue(slow.canPlay(video("H.264", 1080, fps = 30)))
        assertFalse(slow.canPlay(video("H.264", 1080, fps = 60)))
        assertTrue(slow.canPlay(video("H.264", 1080, fps = null)))
    }

    @Test
    fun missingWidthDerivedAt16by9() {
        assertEquals(3840, DecoderSupport.derivedWidth(2160))
        assertEquals(1920, DecoderSupport.derivedWidth(1080))
        assertEquals(1280, DecoderSupport.derivedWidth(720))
        assertEquals(1080, DecoderSupport.derivedWidth(1920, vertical = true))
        // 2560 wide for 1440p: within the 2560x1440 VP9 decoder.
        assertTrue(parrot.canPlay(video("VP9", 1440)))
    }

    @Test
    fun resultsAndCapsAreCached() {
        repeat(3) { parrot.canPlay(video("VP9", 2160)) }
        parrot.canPlay(video("VP9", 1080))
        assertEquals(listOf(DecoderSupport.VP9), queried)
    }

    // --- PlaybackException mapping ---

    @Test
    fun decoderErrorsBecomeUnsupportedFormat() {
        listOf(
            PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
        ).forEach { code ->
            assertEquals(PlaybackIssue(PlaybackIssue.Kind.UnsupportedFormat, "4K VP9"), PlaybackIssue.from(code, "4K VP9"))
        }
    }

    @Test
    fun otherErrorsAreNotExplained() {
        assertNull(PlaybackIssue.from(PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND))
        assertNull(PlaybackIssue.from(PlaybackException.ERROR_CODE_UNSPECIFIED))
        assertNull(PlaybackIssue.from(PlaybackException.ERROR_CODE_DECODING_FAILED))
    }

    @Test
    fun messageAndLabel() {
        val label = PlaybackIssue.formatLabel(DecoderSupport.VP9, 3840, 2160)
        assertEquals("4K VP9", label)
        assertEquals(
            "This video's format (4K VP9) isn't supported by this phone",
            PlaybackIssue(PlaybackIssue.Kind.UnsupportedFormat, label).message,
        )
        assertEquals("1080p H.264", PlaybackIssue.formatLabel(DecoderSupport.AVC, 1080, 1920))
        assertEquals("AV1", PlaybackIssue.formatLabel(DecoderSupport.AV1, -1, -1))
        assertNull(PlaybackIssue.formatLabel(null, -1, -1))
        assertEquals(
            "This video's format isn't supported by this phone",
            PlaybackIssue(PlaybackIssue.Kind.UnsupportedFormat).message,
        )
    }

    @Test
    fun deviceCapPerCodec() {
        assertEquals(app.unchuko.engine.DeviceVideoCap(avc = 1080, vp9 = 1440, av1 = null), parrot.videoCap())
        assertNull(DecoderSupport { emptyList() }.videoCap())
    }

    @Test
    fun exactFrameRateIsUsed() {
        val upTo30 = DecoderSupport { listOf(caps(1920, 1080, maxFps = 29.98)) }
        val f = video("H.264", 1080, fps = 30).copy(frameRate = 29.97)
        assertTrue(upTo30.canPlay(f))
        assertFalse(upTo30.canPlay(f.copy(frameRate = null)))
    }

    @Test
    fun playabilityAdapterForEngine() {
        val p = parrot.asPlayability()
        assertFalse(p.canPlay("VP9", 3840, 2160, 29.97))
        assertTrue(p.canPlay("AV1", null, 0, null))
    }
}
