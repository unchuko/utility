package app.unchuko.downloads

import app.unchuko.data.entities.DownloadTask
import app.unchuko.data.entities.TaskState
import app.unchuko.data.settings.DownloadSettings
import app.unchuko.download.DeviceConditions
import app.unchuko.engine.UpdateOutcome
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class QueuedStatusTest {
    private val onBattery = DeviceConditions(unmetered = true, pluggedIn = false)
    private val onMobileData = DeviceConditions(unmetered = false, pluggedIn = true)
    private val neither = DeviceConditions(unmetered = false, pluggedIn = false)
    private val both = DownloadSettings(wifiOnly = true, whileChargingOnly = true)
    private val none = DownloadSettings(wifiOnly = false, whileChargingOnly = false)

    @Test
    fun unmetSettingWinsOverStoredLine() {
        assertEquals("Waiting for charging", queuedStatus("", both, onBattery))
        assertEquals("Waiting for Wi-Fi", queuedStatus("", both, onMobileData))
        assertEquals("Waiting for Wi-Fi and charging", queuedStatus("", both, neither))
        assertEquals("Waiting for charging", queuedStatus("45% · 2 MiB/s", both, onBattery))
        assertEquals("Waiting for Wi-Fi", queuedStatus("Waiting", both, onMobileData))
    }

    @Test
    fun conditionWithoutItsSettingDoesNotHold() {
        assertEquals("Waiting", queuedStatus("", none, neither))
        assertEquals("Waiting for Wi-Fi", queuedStatus("", both.copy(whileChargingOnly = false), neither))
        assertEquals("Waiting for charging", queuedStatus("", both.copy(wifiOnly = false), neither))
    }

    @Test
    fun satisfiedFallsBackToStoredLineOrWaiting() {
        assertEquals("Waiting", queuedStatus("", both, DeviceConditions.Satisfied))
        assertEquals("Waiting", queuedStatus("Waiting", both, DeviceConditions.Satisfied))
        assertEquals("Network problem", queuedStatus("Network problem", both, DeviceConditions.Satisfied))
    }

    @Test
    fun unknownNetworkClaimsNothing() {
        assertEquals("Waiting", queuedStatus("", both, DeviceConditions(unmetered = null, pluggedIn = true)))
        assertEquals("Waiting for charging", queuedStatus("", both, DeviceConditions(unmetered = null, pluggedIn = false)))
        // Unknown battery state never claims "Waiting for charging".
        assertEquals("Waiting", queuedStatus("", both, DeviceConditions(unmetered = true, pluggedIn = null)))
    }

    @Test
    fun startGateLineIsDroppedOnceTheConditionIsMet() {
        assertEquals("Waiting", queuedStatus("Waiting for charging", both, DeviceConditions.Satisfied))
        assertEquals("Waiting for Wi-Fi", queuedStatus("Waiting for charging", both, onMobileData))
    }

    private val dispatcher = UnconfinedTestDispatcher()

    @Before fun setUp() = Dispatchers.setMain(dispatcher)
    @After fun tearDown() = Dispatchers.resetMain()

    @Test
    fun rowStatusFollowsLiveCharging() = runTest {
        val queued = DownloadTask(
            id = 1, url = "https://youtu.be/1", title = "Video", site = "youtube.com", thumbnailUrl = null,
            requestJson = "{}", state = TaskState.Queued, createdAt = 1,
        )
        val conditions = MutableStateFlow(onBattery)
        val vm = DownloadsViewModel(
            tasks = flowOf(listOf(queued)),
            settings = flowOf(DownloadSettings(wifiOnly = false, whileChargingOnly = true)),
            videoBytes = flowOf(0L),
            musicBytes = flowOf(0L),
            deviceStorage = { null },
            actions = NoopActions,
            conditions = conditions,
        )
        backgroundScope.launch(dispatcher) { vm.state.collect {} }

        assertEquals("Waiting for charging", vm.state.value.inProgress.single().status)
        conditions.value = DeviceConditions.Satisfied // plugged in
        assertEquals("Waiting", vm.state.value.inProgress.single().status)
    }

    private object NoopActions : DownloadActions {
        override suspend fun pause(id: Long) {}
        override suspend fun resume(id: Long) {}
        override suspend fun retry(id: Long) {}
        override suspend fun cancel(id: Long) {}
        override suspend fun pauseAll() {}
        override suspend fun resumeAll() {}
        override suspend fun updateEngine(): UpdateOutcome = UpdateOutcome.UpToDate
        override suspend fun setWifiOnly(on: Boolean) {}
        override suspend fun setWhileCharging(on: Boolean) {}
    }
}
