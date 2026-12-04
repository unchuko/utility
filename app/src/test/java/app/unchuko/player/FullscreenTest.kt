package app.unchuko.player

import android.app.Application
import android.content.pm.ActivityInfo
import androidx.activity.ComponentActivity
import kotlin.test.assertEquals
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
}
