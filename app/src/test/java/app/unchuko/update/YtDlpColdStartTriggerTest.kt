package app.unchuko.update

import android.app.Activity
import android.app.Application
import android.app.Service
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.os.IBinder
import androidx.activity.ComponentActivity
import androidx.test.core.app.ApplicationProvider
import app.unchuko.MainActivity
import app.unchuko.ShareActivity
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The cold-start yt-dlp check fires only when a UI opens in a fresh process, not on background starts. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class YtDlpColdStartTriggerTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private var checks = 0

    /** What UnchukoApp.onCreate does at every process start. */
    private fun processStart() = app.registerActivityLifecycleCallbacks(FirstActivityTrigger { checks++ })

    class BackgroundService : Service() {
        override fun onBind(intent: Intent?): IBinder? = null
    }

    @Test
    fun backgroundOnlyProcessStartDoesNotCheck() {
        processStart()
        // A WorkManager / rules wake-up or the media service: no activity is ever created.
        Robolectric.buildService(BackgroundService::class.java).create().startCommand(0, 1)
        assertEquals(0, checks)
    }

    @Test
    fun firstActivityInFreshProcessChecks() {
        processStart()
        Robolectric.buildActivity(Activity::class.java).create()
        assertEquals(1, checks)
    }

    @Test
    fun secondActivityOrWarmResumeDoesNotCheck() {
        processStart()
        val first = Robolectric.buildActivity(Activity::class.java).create().start().resume()
        first.pause().stop()
        first.restart().start().resume() // warm resume
        Robolectric.buildActivity(ComponentActivity::class.java).create().start().resume() // e.g. share after main
        assertEquals(1, checks)
    }

    @Test
    fun restoredActivityInFreshProcessDoesNotCheck() {
        // Android killed the app in the background; the user returns and the activity is restored from saved state.
        processStart()
        Robolectric.buildActivity(Activity::class.java).create(Bundle()).start().resume()
        // ...and opening another screen in that process is not a fresh open either.
        Robolectric.buildActivity(ComponentActivity::class.java).create().start().resume()
        assertEquals(0, checks)
    }

    @Test
    fun rotationDoesNotCheckAgain() {
        processStart()
        val activity = Robolectric.buildActivity(Activity::class.java).create().start().resume()
        activity.recreate() // configuration change: destroyed and created again with saved state
        activity.recreate()
        assertEquals(1, checks)
    }

    @Test
    fun shareActivityColdStartChecks() {
        // Share runs in the app's own process, so the Application's callbacks see it.
        val pm = app.packageManager
        for (cls in listOf(ShareActivity::class.java, MainActivity::class.java)) {
            assertEquals(app.applicationInfo.processName, pm.getActivityInfo(ComponentName(app, cls), 0).processName)
        }
        processStart()
        // ShareActivity is a ComponentActivity; the trigger does not care which activity comes first.
        Robolectric.buildActivity(ComponentActivity::class.java).create()
        assertEquals(1, checks)
    }
}
