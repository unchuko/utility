package app.unchuko.download

import app.unchuko.data.settings.DownloadSettings
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class DownloadConstraintsSyncTest {
    private class Recorder {
        var reconciles = 0
        val reapplies = mutableListOf<Boolean>()
        var conditions = DeviceConditions(unmetered = false, pluggedIn = false)
        var failReapply = false
    }

    private fun TestScope.start(settings: MutableStateFlow<DownloadSettings>): Recorder {
        val r = Recorder()
        val sync = DownloadConstraintsSync(
            settings = settings,
            conditions = { r.conditions },
            reconcile = { r.reconciles++ },
            reapply = {
                r.reapplies += it
                if (r.failReapply) error("boom")
            },
        )
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { sync.run() }
        return r
    }

    @Test
    fun startupReconcilesOnceThenReappliesOnlyOnRealChanges() = runTest {
        val settings = MutableStateFlow(DownloadSettings(wifiOnly = true, whileChargingOnly = false))
        val r = start(settings)

        assertEquals(1, r.reconciles) // startup: Queued work checked against the current settings
        assertEquals(emptyList(), r.reapplies)

        settings.value = settings.value.copy(whileChargingOnly = true) // stricter, on battery
        settings.value = settings.value.copy(whileChargingOnly = false) // toggled back: relaxing
        settings.value = settings.value.copy(wifiOnly = false) // relaxing
        assertEquals(listOf(true, false, false), r.reapplies)
        assertEquals(1, r.reconciles)
    }

    @Test
    fun stricterButMetDoesNotRestartRunning() = runTest {
        val settings = MutableStateFlow(DownloadSettings(wifiOnly = false, whileChargingOnly = false))
        val r = start(settings)
        r.conditions = DeviceConditions.Satisfied

        settings.value = settings.value.copy(whileChargingOnly = true)
        assertEquals(listOf(false), r.reapplies)
    }

    @Test
    fun otherDownloadSettingsDoNotReenqueue() = runTest {
        val initial = DownloadSettings(wifiOnly = true, whileChargingOnly = true)
        val settings = MutableStateFlow(initial)
        val r = start(settings)

        settings.value = initial.copy(advancedMode = true)
        settings.value = initial.copy(defaultSubtitleLang = "en", onboarded = true)
        settings.value = initial.copy(wifiOnly = true, whileChargingOnly = true) // same constraints, rewritten
        assertEquals(emptyList(), r.reapplies)
        assertEquals(1, r.reconciles)
    }

    @Test
    fun failedReapplyKeepsListening() = runTest {
        val settings = MutableStateFlow(DownloadSettings(wifiOnly = true, whileChargingOnly = false))
        val r = start(settings)
        r.failReapply = true

        settings.value = settings.value.copy(whileChargingOnly = true)
        settings.value = settings.value.copy(whileChargingOnly = false)
        assertEquals(2, r.reapplies.size)
    }

    @Test
    fun restartRunningOnlyWhenStricterAndUnmet() {
        val off = ConstraintSettings(wifiOnly = false, whileCharging = false)
        val wifi = off.copy(wifiOnly = true)
        val charging = off.copy(whileCharging = true)
        val onBattery = DeviceConditions(unmetered = true, pluggedIn = false)
        val onMobile = DeviceConditions(unmetered = false, pluggedIn = true)
        val unknown = DeviceConditions(unmetered = null, pluggedIn = null)

        assertTrue(mustRestartRunning(off, charging, onBattery))
        assertTrue(mustRestartRunning(off, wifi, onMobile))
        assertTrue(mustRestartRunning(off, wifi, unknown)) // unknown network counts as unmet
        assertFalse(mustRestartRunning(off, charging, unknown)) // While charging: only a known unplug
        assertFalse(mustRestartRunning(off, charging, onMobile)) // stricter but met
        assertFalse(mustRestartRunning(off, wifi, onBattery))
        assertFalse(mustRestartRunning(charging, off, onBattery)) // relaxing
        assertFalse(mustRestartRunning(wifi, off, onMobile))
        assertFalse(mustRestartRunning(wifi, charging, DeviceConditions.Satisfied)) // swap, both met
        assertTrue(mustRestartRunning(wifi, charging, onBattery)) // swap, charging unmet
    }
}
