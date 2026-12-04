package app.unchuko.player

import android.app.Application
import android.content.pm.ActivityInfo
import androidx.activity.ComponentActivity
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class FullscreenTest {
    @Test
    fun enterFullscreenSetsLandscape() {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        activity.setVideoFullscreen(true)
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE, activity.requestedOrientation)
    }

    @Test
    fun exitFullscreenRestores() {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        activity.setVideoFullscreen(true)
        activity.setVideoFullscreen(false)
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED, activity.requestedOrientation)
    }

    @Test
    fun exitWhileLandscapeHoldsPortraitUntilUpright() {
        // Wide video, ⛶ on: landscape locked (wins over a stale hold).
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE, videoOrientation(fullscreen = true, vertical = false, holdPortrait = false))
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE, videoOrientation(fullscreen = true, vertical = false, holdPortrait = true))
        // Exit (button or Back) while the phone is sideways: portrait is forced...
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, videoOrientation(fullscreen = false, vertical = false, holdPortrait = true))
        // ...until the phone is held upright, then auto-rotate is back.
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED, videoOrientation(fullscreen = false, vertical = false, holdPortrait = false))
    }

    @Test
    fun verticalVideoStaysPortrait() {
        // 9:16 (Shorts, reels): ⛶ keeps portrait (bars hide, video fills the screen)...
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, videoOrientation(fullscreen = true, vertical = true, holdPortrait = false))
        // ...and without ⛶ the player screen locks portrait, so turning the phone doesn't rotate.
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, videoOrientation(fullscreen = false, vertical = true, holdPortrait = false))
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, videoOrientation(fullscreen = false, vertical = true, holdPortrait = true))
    }

    @Test
    fun verticalMeansTallerOrSquareOnceKnown() {
        assertTrue(isVerticalVideo(width = 1080, height = 1920))
        assertTrue(isVerticalVideo(width = 1080, height = 1080)) // square counts as vertical
        assertFalse(isVerticalVideo(width = 1920, height = 1080))
        assertFalse(isVerticalVideo(width = 0, height = 0)) // unknown: treat as wide until known
        assertFalse(isVerticalVideo(width = 0, height = 1920))
    }

    @Test
    fun uprightPortraitDetection() {
        listOf(0, 10, 30, 330, 359).forEach { assertTrue(isUprightPortrait(it), "$it°") }
        listOf(-1, 45, 90, 180, 270, 315).forEach { assertFalse(isUprightPortrait(it), "$it°") }
    }
}
