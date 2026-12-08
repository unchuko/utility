package app.unchuko.player

import androidx.compose.ui.unit.IntSize
import kotlin.test.assertEquals
import org.junit.Test

class PlayerGesturesTest {
    @Test
    fun pinchSnapsPastTheThresholdsAndOtherwiseKeepsTheZoom() {
        assertEquals(VideoZoom.Fill, zoomAfterPinch(VideoZoom.Fit, 1.3f))
        assertEquals(VideoZoom.Fit, zoomAfterPinch(VideoZoom.Fill, 0.7f))
        // A small spread either way changes nothing: no in-between scale.
        assertEquals(VideoZoom.Fit, zoomAfterPinch(VideoZoom.Fit, 1.05f))
        assertEquals(VideoZoom.Fill, zoomAfterPinch(VideoZoom.Fill, 0.95f))
        assertEquals(VideoZoom.Fill, zoomAfterPinch(VideoZoom.Fill, 1.5f))
        assertEquals(VideoZoom.Fit, zoomAfterPinch(VideoZoom.Fit, 0.5f))
    }

    @Test
    fun holdZonesAreThePhysicalThirds() {
        assertEquals(HoldZone.Left, holdZone(10f, 300))
        assertEquals(HoldZone.Middle, holdZone(150f, 300))
        assertEquals(HoldZone.Right, holdZone(290f, 300))
        assertEquals(HoldZone.Middle, holdZone(10f, 0))
    }

    @Test
    fun fitLetterboxesAndFillCovers() {
        // A 2:1 picture on a 1000 x 1000 stage.
        assertEquals(IntSize(1000, 500), videoFrameSize(1000, 1000, 2f, VideoZoom.Fit))
        assertEquals(IntSize(2000, 1000), videoFrameSize(1000, 1000, 2f, VideoZoom.Fill))
        // A 9:16 picture on a 16:9 stage.
        assertEquals(IntSize(506, 900), videoFrameSize(1600, 900, 9f / 16f, VideoZoom.Fit))
        assertEquals(IntSize(1600, 2844), videoFrameSize(1600, 900, 9f / 16f, VideoZoom.Fill))
        assertEquals("Zoomed to fill", zoomLabel(VideoZoom.Fill))
        assertEquals("Original", zoomLabel(VideoZoom.Fit))
    }
}
