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
        // ⛶ on: landscape locked (wins over a stale hold).
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE, videoOrientation(fullscreenRequested = true, holdPortrait = false))
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE, videoOrientation(fullscreenRequested = true, holdPortrait = true))
        // Exit (button or Back) while the phone is sideways: portrait is forced...
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, videoOrientation(fullscreenRequested = false, holdPortrait = true))
        // ...until the phone is held upright, then auto-rotate is back.
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED, videoOrientation(fullscreenRequested = false, holdPortrait = false))
    }

    @Test
    fun uprightPortraitDetection() {
        listOf(0, 10, 30, 330, 359).forEach { assertTrue(isUprightPortrait(it), "$it°") }
        listOf(-1, 45, 90, 180, 270, 315).forEach { assertFalse(isUprightPortrait(it), "$it°") }
    }
}
