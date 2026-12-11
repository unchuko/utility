package app.unchuko.update

import android.content.SharedPreferences
import app.unchuko.engine.UpdateOutcome
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class YtDlpDailyCheckTest {
    private val prefs = FakePrefs()
    private var outcome: UpdateOutcome = UpdateOutcome.UpToDate
    private var updateCalls = 0
    private var recorded: UpdateOutcome? = null
    private var recordedAt: Long? = null
    private var announced: String? = null
    private var currentTime = 0L
    private var networkAllowed = true
    private var downloadsRunning = false
    private var appVersion = 3L

    private fun checker() = YtDlpDailyCheck(
        prefs = prefs,
        update = { updateCalls++; outcome },
        record = { o, at -> recorded = o; recordedAt = at },
        now = { currentTime },
        networkAllowed = { networkAllowed },
        downloadsRunning = { downloadsRunning },
        appVersion = appVersion,
        onUpdated = { announced = it },
    )

    private val hour = 60 * 60 * 1000L

    @Test
    fun recordsTheTimeTheCheckStarted() = runTest {
        currentTime = 1000L
        val c = YtDlpDailyCheck(
            prefs = prefs,
            update = { currentTime = 9000L; UpdateOutcome.UpToDate }, // the check takes a while
            record = { o, at -> recorded = o; recordedAt = at },
            now = { currentTime },
            networkAllowed = { true },
        )
        c.runIfDue()
        assertEquals(1000L, recordedAt)
    }

    @Test
    fun runsWhenNeverChecked() = runTest {
        currentTime = 1000L
        assertEquals(CheckRun.Ran(UpdateOutcome.UpToDate), checker().runIfDue())
        assertEquals(UpdateOutcome.UpToDate, recorded)
        assertEquals(1000L, prefs.storage["ytdlp_last_check_ms"])
        assertEquals(3L, prefs.storage["ytdlp_checked_app_version"])
    }

    @Test
    fun skipsWithin24hForTheSameAppVersion() = runTest {
        currentTime = 1000L
        checker().runIfDue()
        currentTime += 12 * hour
        assertEquals(CheckRun.NotDue, checker().runIfDue())
        assertEquals(1, updateCalls)
    }

    @Test
    fun runsAfter24h() = runTest {
        currentTime = 1000L
        checker().runIfDue()
        currentTime += 24 * hour
        assertTrue(checker().runIfDue() is CheckRun.Ran)
        assertEquals(2, updateCalls)
    }

    @Test
    fun appUpdateIgnoresTheThrottle() = runTest {
        currentTime = 1000L
        checker().runIfDue()
        currentTime += hour
        appVersion = 4L
        assertTrue(checker().runIfDue() is CheckRun.Ran)
    }

    @Test
    fun failureRetriesAfterAnHourNotADay() = runTest {
        currentTime = 1000L
        outcome = UpdateOutcome.Failed("timeout")
        checker().runIfDue()
        // The first-run marker is set on failure too: retries follow the 1 h gap, not every cold start.
        currentTime += 1
        assertEquals(CheckRun.NotDue, checker().runIfDue())
        currentTime += hour
        assertTrue(checker().runIfDue() is CheckRun.Ran)
        assertEquals(2, updateCalls)
    }

    @Test
    fun coldStartChecksEvenWithin24h() = runTest {
        currentTime = 1000L
        checker().runOnColdStart()
        currentTime += 10 * 60_000L // reopened 10 min later, same app version
        assertTrue(checker().runOnColdStart() is CheckRun.Ran)
        assertEquals(2, updateCalls)
    }

    @Test
    fun coldStartSkipsWithinSafetyFloor() = runTest {
        currentTime = 1000L
        checker().runOnColdStart()
        currentTime += YtDlpSchedule.COLD_START_FLOOR_MS - 1 // crash / restart loop
        assertEquals(CheckRun.NotDue, checker().runOnColdStart())
        currentTime += 1
        assertTrue(checker().runOnColdStart() is CheckRun.Ran)
        assertEquals(2, updateCalls)
    }

    @Test
    fun failedCheckDoesNotBlockNextColdStart() = runTest {
        currentTime = 1000L
        outcome = UpdateOutcome.Failed("timeout")
        checker().runOnColdStart()
        currentTime += 5 * 60_000L // well inside the worker's 1 h failure gap
        outcome = UpdateOutcome.UpToDate
        assertEquals(CheckRun.Ran(UpdateOutcome.UpToDate), checker().runOnColdStart())
        // The worker keeps its 1 h failure gap.
        outcome = UpdateOutcome.Failed("timeout")
        currentTime += YtDlpSchedule.COLD_START_FLOOR_MS
        checker().runOnColdStart()
        currentTime += 5 * 60_000L
        assertEquals(CheckRun.NotDue, checker().runIfDue(YtDlpSchedule.WORKER_MIN_GAP_MS))
    }

    @Test
    fun busyDefersAsBefore() = runTest {
        downloadsRunning = true
        val run = checker().runOnColdStart()
        assertEquals(CheckRun.Busy, run)
        assertEquals(0, updateCalls)
        assertNull(recorded)
        assertNull(prefs.storage["ytdlp_last_check_ms"])
        assertEquals(15L, YtDlpCheckScheduler.retryDelayAfterLaunch(run))
    }

    @Test
    fun everyCompletedCheckIsRecorded() = runTest {
        val outcomes = listOf(UpdateOutcome.UpToDate, UpdateOutcome.Updated("2026.12.01"), UpdateOutcome.Failed("x"))
        currentTime = 1000L
        for (o in outcomes) {
            outcome = o
            recorded = null
            currentTime += YtDlpSchedule.COLD_START_FLOOR_MS
            assertEquals(CheckRun.Ran(o), checker().runOnColdStart())
            assertEquals(o, recorded)
            assertEquals(currentTime, recordedAt)
        }
    }

    @Test
    fun concurrentChecksFetchOnce() = runTest {
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        val c = YtDlpDailyCheck(prefs, { updateCalls++; gate.await(); UpdateOutcome.Updated("2026.11.23") },
            { o, _ -> recorded = o }, { 1000L }, { true }, appVersion = 3L)
        val a = async { c.runIfDue() }
        val b = async { c.runIfDue(YtDlpSchedule.WORKER_MIN_GAP_MS) }
        testScheduler.advanceUntilIdle()
        gate.complete(Unit)
        val runs = listOf(a.await(), b.await())
        assertEquals(1, updateCalls)
        assertTrue(CheckRun.NotDue in runs)
        assertEquals(UpdateOutcome.Updated("2026.11.23"), recorded)
    }

    @Test
    fun failureGapIsAnHourOnceTheVersionWasChecked() {
        assertFalse(YtDlpSchedule.isDue(now = 30 * 60_000L, lastCheckMs = 1, lastFailed = true, checkedAppVersion = 3, appVersion = 3))
        assertTrue(YtDlpSchedule.isDue(now = hour + 1, lastCheckMs = 1, lastFailed = true, checkedAppVersion = 3, appVersion = 3))
        assertFalse(YtDlpSchedule.isDue(now = hour + 1, lastCheckMs = 1, lastFailed = false, checkedAppVersion = 3, appVersion = 3))
    }

    @Test
    fun clockGoingBackIsDue() {
        assertTrue(YtDlpSchedule.isDue(now = 10, lastCheckMs = 1000, lastFailed = false, checkedAppVersion = 3, appVersion = 3))
    }

    @Test
    fun workerGapIsShorterThanTheLaunchGap() {
        val last = 1L
        val now = last + 13 * hour
        assertFalse(YtDlpSchedule.isDue(now, last, false, 3, 3))
        assertTrue(YtDlpSchedule.isDue(now, last, false, 3, 3, minGapMs = YtDlpSchedule.WORKER_MIN_GAP_MS))
    }

    @Test
    fun skipsWhenNetworkNotAllowedWithoutRecording() = runTest {
        networkAllowed = false
        assertEquals(CheckRun.NoNetwork, checker().runIfDue())
        assertEquals(0, updateCalls)
        assertNull(prefs.storage["ytdlp_last_check_ms"])
    }

    @Test
    fun skipsWithoutRecordingWhileDownloadRunning() = runTest {
        downloadsRunning = true
        assertEquals(CheckRun.Busy, checker().runIfDue())
        assertNull(recorded)
        downloadsRunning = false
        assertTrue(checker().runIfDue() is CheckRun.Ran)
    }

    @Test
    fun exceptionBecomesFailed() = runTest {
        val c = YtDlpDailyCheck(prefs, { error("boom") }, { o, _ -> recorded = o }, { 5L }, { true })
        assertEquals(CheckRun.Ran(UpdateOutcome.Failed("boom")), c.runIfDue())
        assertEquals(true, prefs.storage["ytdlp_last_check_failed"])
    }

    @Test
    fun announcesOnlyInstalledUpdates() = runTest {
        checker().runIfDue()
        assertNull(announced)
        outcome = UpdateOutcome.Updated("2026.11.23")
        appVersion = 9L
        checker().runIfDue()
        assertEquals("2026.11.23", announced)
    }

    @Test
    fun constraintsFollowWifiOnly() {
        val wifi = YtDlpSchedule.constraints(wifiOnly = true)
        assertEquals(androidx.work.NetworkType.UNMETERED, wifi.requiredNetworkType)
        assertTrue(wifi.requiresBatteryNotLow())
        assertEquals(androidx.work.NetworkType.CONNECTED, YtDlpSchedule.constraints(false).requiredNetworkType)
    }

    @Test
    fun launchRetryDecisions() {
        assertEquals(0L, YtDlpCheckScheduler.retryDelayAfterLaunch(CheckRun.NoNetwork))
        assertEquals(15L, YtDlpCheckScheduler.retryDelayAfterLaunch(CheckRun.Busy))
        assertEquals(60L, YtDlpCheckScheduler.retryDelayAfterLaunch(CheckRun.Ran(UpdateOutcome.Failed("x"))))
        assertNull(YtDlpCheckScheduler.retryDelayAfterLaunch(CheckRun.Ran(UpdateOutcome.UpToDate)))
        assertNull(YtDlpCheckScheduler.retryDelayAfterLaunch(CheckRun.NotDue))
    }
}

/** Map-backed SharedPreferences for JVM tests. */
class FakePrefs : SharedPreferences {
    val storage = mutableMapOf<String, Any?>()
    override fun getAll(): MutableMap<String, *> = storage
    override fun getString(key: String, defValue: String?): String? = storage[key] as? String ?: defValue
    override fun getStringSet(key: String, defValues: MutableSet<String>?): MutableSet<String>? = defValues
    override fun getInt(key: String, defValue: Int): Int = storage[key] as? Int ?: defValue
    override fun getLong(key: String, defValue: Long): Long = storage[key] as? Long ?: defValue
    override fun getFloat(key: String, defValue: Float): Float = storage[key] as? Float ?: defValue
    override fun getBoolean(key: String, defValue: Boolean): Boolean = storage[key] as? Boolean ?: defValue
    override fun contains(key: String): Boolean = key in storage
    override fun edit(): SharedPreferences.Editor = Editor()
    override fun registerOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) {}
    override fun unregisterOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) {}

    private inner class Editor : SharedPreferences.Editor {
        override fun putString(key: String, value: String?) = apply { storage[key] = value }
        override fun putStringSet(key: String, values: MutableSet<String>?) = apply { storage[key] = values }
        override fun putInt(key: String, value: Int) = apply { storage[key] = value }
        override fun putLong(key: String, value: Long) = apply { storage[key] = value }
        override fun putFloat(key: String, value: Float) = apply { storage[key] = value }
        override fun putBoolean(key: String, value: Boolean) = apply { storage[key] = value }
        override fun remove(key: String) = apply { storage.remove(key) }
        override fun clear() = apply { storage.clear() }
        override fun commit(): Boolean = true
        override fun apply() {}
    }
}
