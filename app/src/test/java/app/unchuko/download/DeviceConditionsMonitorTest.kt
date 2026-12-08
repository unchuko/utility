package app.unchuko.download

import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.BatteryManager
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertNull

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class DeviceConditionsMonitorTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun battery(plugged: Int, status: Int) = Intent(Intent.ACTION_BATTERY_CHANGED)
        .putExtra(BatteryManager.EXTRA_PLUGGED, plugged)
        .putExtra(BatteryManager.EXTRA_STATUS, status)

    @Suppress("DEPRECATION") // the system's battery intent is sticky; tests stand in for it
    private fun setBattery(plugged: Int, status: Int) {
        context.sendStickyBroadcast(battery(plugged, status))
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun pluggedMeansAnyPowerSourceWhateverTheStatus() {
        val m = DeviceConditionsMonitor.Companion
        assertEquals(true, m.pluggedFrom(battery(BatteryManager.BATTERY_PLUGGED_AC, BatteryManager.BATTERY_STATUS_CHARGING)))
        // 80 % battery protection: on the charger but "not charging".
        assertEquals(true, m.pluggedFrom(battery(BatteryManager.BATTERY_PLUGGED_USB, BatteryManager.BATTERY_STATUS_NOT_CHARGING)))
        assertEquals(true, m.pluggedFrom(battery(BatteryManager.BATTERY_PLUGGED_WIRELESS, BatteryManager.BATTERY_STATUS_FULL)))
        assertEquals(false, m.pluggedFrom(battery(0, BatteryManager.BATTERY_STATUS_DISCHARGING)))
        assertNull(m.pluggedFrom(null)) // no battery state: unknown
        assertNull(m.pluggedFrom(Intent(Intent.ACTION_BATTERY_CHANGED))) // no plugged extra: unknown
    }

    @Test
    fun currentReadsTheStickyBatteryState() {
        val monitor = DeviceConditionsMonitor(context)
        setBattery(BatteryManager.BATTERY_PLUGGED_AC, BatteryManager.BATTERY_STATUS_NOT_CHARGING)
        assertEquals(true, monitor.current().pluggedIn)
        setBattery(0, BatteryManager.BATTERY_STATUS_DISCHARGING)
        assertEquals(false, monitor.current().pluggedIn)
    }

    @Test
    fun everyEventReReadsTheCurrentStateSoOutOfOrderEventsCantWin() = runTest {
        val monitor = DeviceConditionsMonitor(context)
        setBattery(BatteryManager.BATTERY_PLUGGED_AC, BatteryManager.BATTERY_STATUS_CHARGING)
        val seen = mutableListOf<Boolean?>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { monitor.pluggedIn().collect { seen += it } }
        assertEquals(listOf<Boolean?>(true), seen)

        // Unplugged: the sticky state changes first, then a late POWER_CONNECTED (queued before the unplug)
        // arrives. It's only a "something changed" signal; the current state says unplugged.
        setBattery(0, BatteryManager.BATTERY_STATUS_DISCHARGING)
        context.sendBroadcast(Intent(Intent.ACTION_POWER_CONNECTED))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf<Boolean?>(true, false), seen)

        // Replugged, and a stale POWER_DISCONNECTED follows: still plugged in.
        setBattery(BatteryManager.BATTERY_PLUGGED_USB, BatteryManager.BATTERY_STATUS_NOT_CHARGING)
        context.sendBroadcast(Intent(Intent.ACTION_POWER_DISCONNECTED))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf<Boolean?>(true, false, true), seen)
    }
}
