package app.unchuko.download

import app.unchuko.data.entities.DownloadTask
import app.unchuko.data.entities.TaskState
import app.unchuko.data.settings.DownloadSettings
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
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
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class ConstraintWatcherTest {
    private val plugged = DeviceConditions(unmetered = true, pluggedIn = true)
    private val unplugged = DeviceConditions(unmetered = true, pluggedIn = false)
    private val chargingOnly = DownloadSettings(wifiOnly = false, whileChargingOnly = true)

    private class Rig(
        val settings: MutableStateFlow<DownloadSettings>,
        val tasks: MutableStateFlow<List<DownloadTask>>,
        val device: MutableStateFlow<DeviceConditions>,
    ) {
        val forced = mutableListOf<List<Long>>()
        var reconciles = 0
        var deviceCollectors = 0
        val logs = mutableListOf<String>()
        val pauses get() = forced.size
    }

    private fun task(id: Long, state: TaskState) = DownloadTask(
        id = id, url = "https://youtube.com/watch?v=$id", title = "T$id", site = "youtube.com",
        thumbnailUrl = null, requestJson = "{}", state = state, createdAt = id,
    )

    private fun TestScope.start(
        settings: DownloadSettings = chargingOnly,
        tasks: List<DownloadTask> = listOf(task(1, TaskState.Running), task(2, TaskState.Queued)),
        device: DeviceConditions = plugged,
        conditions: ((Rig) -> Flow<DeviceConditions>)? = null,
    ): Rig {
        val rig = Rig(MutableStateFlow(settings), MutableStateFlow(tasks), MutableStateFlow(device))
        val watcher = ConstraintWatcher(
            settings = rig.settings,
            tasks = rig.tasks,
            conditions = conditions?.invoke(rig)
                ?: rig.device.onStart { rig.deviceCollectors++ }.onCompletion { rig.deviceCollectors-- },
            pauseRunning = { ids ->
                rig.forced += ids
                // What DownloadQueue.requeueRunningForConstraints does to the rows.
                rig.tasks.value = rig.tasks.value.map {
                    if (it.id in ids && it.state == TaskState.Running) it.copy(state = TaskState.Queued) else it
                }
                ids
            },
            reconcile = { rig.reconciles++ },
            log = { msg, _ -> rig.logs += msg },
        )
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { watcher.run() }
        runCurrent()
        return rig
    }

    @Test
    fun unplugWhileChargingOnlyForceRequeuesRunningAfterGrace() = runTest {
        val rig = start()

        rig.device.value = unplugged
        advanceTimeBy(ConstraintWatcher.CHARGING_GRACE_MS - 1)
        assertEquals(0, rig.pauses)
        advanceTimeBy(2)
        assertEquals(listOf(listOf(1L)), rig.forced)
        assertEquals(listOf(TaskState.Queued, TaskState.Queued), rig.tasks.value.map { it.state })
        assertTrue(rig.logs.single().startsWith("task 1 forced requeue kind=charging pluggedIn=false"))

        advanceTimeBy(60_000) // stays unplugged, nothing Running: no repeat
        assertEquals(1, rig.pauses)
    }

    @Test
    fun unplugBlipShorterThanGraceChangesNothing() = runTest {
        val rig = start()

        rig.device.value = unplugged
        advanceTimeBy(2_000)
        rig.device.value = plugged
        advanceTimeBy(60_000)

        assertEquals(0, rig.pauses)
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
    fun replugReEnqueuesWaitingRowsAfterDebounce() = runTest {
        val rig = start()
        rig.device.value = unplugged
        advanceTimeBy(ConstraintWatcher.CHARGING_GRACE_MS + 1)
        val before = rig.reconciles

        rig.device.value = plugged
        advanceTimeBy(ConstraintWatcher.CHARGING_GRACE_MS - 1)
        assertEquals(before, rig.reconciles) // a replug blip doesn't count yet
        advanceTimeBy(2)
        assertEquals(before + 1, rig.reconciles)
        assertEquals(1, rig.pauses)
    }

    @Test
    fun forcedRequeueIsCappedPerUnplugEpisode() = runTest {
        val rig = start()
        rig.device.value = unplugged
        advanceTimeBy(ConstraintWatcher.CHARGING_GRACE_MS + 1)

        // Something (a device whose gate reads differently) keeps starting it again.
        repeat(5) {
            rig.tasks.value = listOf(task(1, TaskState.Running), task(2, TaskState.Queued))
            runCurrent()
        }
        assertEquals(ConstraintWatcher.MAX_FORCED_PER_EPISODE, rig.pauses)
        assertEquals(TaskState.Running, rig.tasks.value.first().state) // left alone now
        assertEquals(1, rig.logs.count { "cap reached" in it })

        // A new episode (replugged long enough, then unplugged) starts counting again.
        rig.device.value = plugged
        advanceTimeBy(ConstraintWatcher.CHARGING_GRACE_MS + 1)
        rig.device.value = unplugged
        advanceTimeBy(ConstraintWatcher.CHARGING_GRACE_MS + 1)
        assertEquals(ConstraintWatcher.MAX_FORCED_PER_EPISODE + 1, rig.pauses)
    }

    @Test
    fun taskStartingWhileStillUnpluggedIsForcedToo() = runTest {
        val rig = start()
        rig.device.value = unplugged
        advanceTimeBy(ConstraintWatcher.CHARGING_GRACE_MS + 1)

        // A worker that was waiting for a slot started anyway.
        rig.tasks.value = listOf(task(1, TaskState.Queued), task(2, TaskState.Running))
        runCurrent()
        assertEquals(listOf(listOf(1L), listOf(2L)), rig.forced)
    }

    @Test
    fun turningTheSettingOnWhileUnpluggedPausesAfterGrace() = runTest {
        val rig = start(settings = DownloadSettings(wifiOnly = false, whileChargingOnly = false), device = unplugged)

        rig.settings.value = chargingOnly
        advanceTimeBy(ConstraintWatcher.CHARGING_GRACE_MS + 1)
        assertEquals(1, rig.pauses)
    }

    @Test
    fun wifiOnlyLeavingWifiPausesAfterTheLongerGrace() = runTest {
        val rig = start(settings = DownloadSettings(wifiOnly = true, whileChargingOnly = false))

        rig.device.value = DeviceConditions(unmetered = false, pluggedIn = false)
        advanceTimeBy(ConstraintWatcher.CHARGING_GRACE_MS + 1)
        assertEquals(0, rig.pauses) // a Wi-Fi hand-over falls back to mobile data for a few seconds
        advanceTimeBy(ConstraintWatcher.WIFI_GRACE_MS)
        assertEquals(1, rig.pauses)
        assertTrue(rig.logs.single().contains("kind=wifi pluggedIn=false network=metered-or-none"))
    }

    @Test
    fun unknownConditionsNeverPause() = runTest {
        val rig = start(settings = DownloadSettings(wifiOnly = true, whileChargingOnly = true))

        rig.device.value = DeviceConditions(unmetered = null, pluggedIn = null)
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

    @Test
    fun aFailingConditionsFlowIsLoggedAndTheWatchRestarts() = runTest {
        var attempts = 0
        val rig = start(conditions = { rig ->
            flow {
                if (attempts++ == 0) error("receiver registration failed")
                rig.device.collect { emit(it) }
            }
        })
        assertEquals(1, rig.logs.count { "restarting" in it })

        advanceTimeBy(10_000) // restarted
        rig.device.value = unplugged
        advanceTimeBy(ConstraintWatcher.CHARGING_GRACE_MS + 1)
        assertEquals(1, rig.pauses)
    }
}
