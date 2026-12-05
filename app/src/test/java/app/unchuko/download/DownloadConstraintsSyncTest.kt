package app.unchuko.download

import app.unchuko.data.settings.DownloadSettings
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class DownloadConstraintsSyncTest {
    @Test
    fun reappliesOnlyOnRealConstraintChanges() = runTest {
        val settings = MutableStateFlow(DownloadSettings(wifiOnly = true, whileChargingOnly = false))
        var calls = 0
        val sync = DownloadConstraintsSync(settings) { calls++ }
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { sync.run() }

        assertEquals(0, calls) // startup value: nothing changed

        settings.value = settings.value.copy(whileChargingOnly = true)
        assertEquals(1, calls)

        settings.value = settings.value.copy(whileChargingOnly = false) // toggled back
        assertEquals(2, calls)

        settings.value = settings.value.copy(wifiOnly = false)
        assertEquals(3, calls)
    }

    @Test
    fun otherDownloadSettingsDoNotReenqueue() = runTest {
        val start = DownloadSettings(wifiOnly = true, whileChargingOnly = true)
        val settings = MutableStateFlow(start)
        var calls = 0
        val sync = DownloadConstraintsSync(settings) { calls++ }
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { sync.run() }

        settings.value = start.copy(advancedMode = true)
        settings.value = start.copy(defaultSubtitleLang = "en", onboarded = true)
        settings.value = start.copy(wifiOnly = true, whileChargingOnly = true) // same constraints, rewritten
        assertEquals(0, calls)
    }

    @Test
    fun failedReapplyKeepsListening() = runTest {
        val settings = MutableStateFlow(DownloadSettings(wifiOnly = true, whileChargingOnly = false))
        var calls = 0
        val sync = DownloadConstraintsSync(settings) {
            calls++
            error("boom")
        }
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { sync.run() }

        settings.value = settings.value.copy(whileChargingOnly = true)
        settings.value = settings.value.copy(whileChargingOnly = false)
        assertEquals(2, calls)
    }
}
