package app.unchuko.download

import app.unchuko.data.entities.DownloadTask
import app.unchuko.data.entities.TaskState
import app.unchuko.data.settings.DownloadSettings
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class ConstraintWatcherTest {
    private val charging = DeviceConditions(unmetered = true, charging = true)
    private val unplugged = DeviceConditions(unmetered = true, charging = false)

    private class Rig(
        val settings: MutableStateFlow<DownloadSettings>,
        val tasks: MutableStateFlow<List<DownloadTask>>,
        val device: MutableStateFlow<DeviceConditions>,
    ) {
        var pauses = 0
        var reconciles = 0
        var deviceCollectors = 0
    }

    private fun task(id: Long, state: TaskState) = DownloadTask(
        id = id, url = "https://youtube.com/watch?v=$id", title = "T$id", site = "youtube.com",
        thumbnailUrl = null, requestJson = "{}", state = state, createdAt = id,
    )

    private fun TestScope.start(
        settings: DownloadSettings = DownloadSettings(wifiOnly = false, whileChargingOnly = true),
        tasks: List<DownloadTask> = listOf(task(1, TaskState.Running), task(2, TaskState.Queued)),
        device: DeviceConditions = charging,
    ): Rig {
        val rig = Rig(MutableStateFlow(settings), MutableStateFlow(tasks), MutableStateFlow(device))
        val watcher = ConstraintWatcher(
            settings = rig.settings,
            tasks = rig.tasks,
            conditions = rig.device.onStart { rig.deviceCollectors++ }.onCompletion { rig.deviceCollectors-- },
            pauseRunning = {
                rig.pauses++
                // What DownloadQueue.requeueRunningForConstraints does to the rows.
                rig.tasks.value = rig.tasks.value.map {
                    if (it.state == TaskState.Running) it.copy(state = TaskState.Queued) else it
                }
            },
            reconcile = { rig.reconciles++ },
        )
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { watcher.run() }
        runCurrent()
        return rig
    }

    @Test
    fun unplugWhileChargingOnlyPausesRunningAfterGrace() = runTest {
        val rig = start()

        rig.device.value = unplugged
        advanceTimeBy(ConstraintWatcher.GRACE_MS - 1)
        assertEquals(0, rig.pauses)
        advanceTimeBy(2)
        assertEquals(1, rig.pauses)
        assertEquals(listOf(TaskState.Queued, TaskState.Queued), rig.tasks.value.map { it.state })

        advanceTimeBy(60_000) // stays unplugged, nothing Running: no repeat
        assertEquals(1, rig.pauses)
    }

    @Test
    fun unplugBlipShorterThanGraceChangesNothing() = runTest {
        val rig = start()

        rig.device.value = unplugged
        advanceTimeBy(2_000)
        rig.device.value = charging
        advanceTimeBy(60_000)

        assertEquals(0, rig.pauses)
        assertEquals(0, rig.reconciles)
        assertEquals(TaskState.Running, rig.tasks.value.first().state)
    }

    @Test
    fun settingOffUnplugDoesNothing() = runTest {
        val rig = start(settings = DownloadSettings(wifiOnly = false, whileChargingOnly = false))

        rig.device.value = unplugged
        advanceTimeBy(60_000)

        assertEquals(0, rig.pauses)
        assertEquals(TaskState.Running, rig.tasks.value.first().state)
    }

    @Test
    fun replugReconcilesSoWorkExists() = runTest {
        val rig = start()
        rig.device.value = unplugged
        advanceTimeBy(ConstraintWatcher.GRACE_MS + 1)
        assertEquals(1, rig.pauses)

        rig.device.value = charging
        runCurrent()
        assertEquals(1, rig.reconciles)
        assertEquals(1, rig.pauses)
    }

    @Test
    fun taskStartingWhileStillUnpluggedIsPausedToo() = runTest {
        val rig = start()
        rig.device.value = unplugged
        advanceTimeBy(ConstraintWatcher.GRACE_MS + 1)
        assertEquals(1, rig.pauses)

        // A waiting worker got the freed slot and started anyway.
        rig.tasks.value = listOf(task(1, TaskState.Queued), task(2, TaskState.Running))
        runCurrent()
        assertEquals(2, rig.pauses)
    }

    @Test
    fun turningTheSettingOnWhileUnpluggedPausesAfterGrace() = runTest {
        val rig = start(settings = DownloadSettings(wifiOnly = false, whileChargingOnly = false), device = unplugged)

        rig.settings.value = rig.settings.value.copy(whileChargingOnly = true)
        advanceTimeBy(ConstraintWatcher.GRACE_MS + 1)
        assertEquals(1, rig.pauses)
    }

    @Test
    fun wifiOnlyLeavingWifiPausesRunning() = runTest {
        val rig = start(settings = DownloadSettings(wifiOnly = true, whileChargingOnly = false))

        rig.device.value = DeviceConditions(unmetered = false, charging = false)
        advanceTimeBy(ConstraintWatcher.GRACE_MS + 1)
        assertEquals(1, rig.pauses)
    }

    @Test
    fun unknownConditionsNeverPause() = runTest {
        val rig = start(settings = DownloadSettings(wifiOnly = true, whileChargingOnly = true))

        rig.device.value = DeviceConditions(unmetered = null, charging = null)
        advanceTimeBy(60_000)
        assertEquals(0, rig.pauses)
    }

    @Test
    fun watchesTheDeviceOnlyWhileDownloadsAreActive() = runTest {
        val rig = start(tasks = listOf(task(1, TaskState.Done)))
        assertEquals(0, rig.deviceCollectors)

        rig.tasks.value = listOf(task(1, TaskState.Done), task(2, TaskState.Queued))
        runCurrent()
        assertEquals(1, rig.deviceCollectors)

        rig.tasks.value = listOf(task(1, TaskState.Done), task(2, TaskState.Paused))
        runCurrent()
        assertEquals(0, rig.deviceCollectors)
        rig.device.value = unplugged
        advanceTimeBy(60_000)
        assertEquals(0, rig.pauses)
    }
}
