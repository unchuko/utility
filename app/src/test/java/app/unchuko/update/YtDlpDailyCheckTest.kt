package app.unchuko.update

import android.content.SharedPreferences
import app.unchuko.engine.UpdateOutcome
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class YtDlpDailyCheckTest {
    private lateinit var prefs: FakePrefs
    private var updateCalled = false
    private var recordedOutcome: UpdateOutcome? = null
    private var currentTime = 0L
    private var networkAllowed = true
    private var downloadsRunning = false

    @Before
    fun setup() {
        prefs = FakePrefs()
        updateCalled = false
        recordedOutcome = null
        currentTime = 0L
        networkAllowed = true
        downloadsRunning = false
    }

    private fun createChecker() = YtDlpDailyCheck(
        prefs = prefs,
        update = {
            updateCalled = true
            UpdateOutcome.UpToDate
        },
        record = { recordedOutcome = it },
        now = { currentTime },
        networkAllowed = { networkAllowed },
        downloadsRunning = { downloadsRunning }
    )

    @Test
    fun runsWhenNeverChecked() = runTest {
        currentTime = 1000L

        val checker = createChecker()
        val ran = checker.runIfDue()

        assertTrue(ran)
        assertTrue(updateCalled)
        assertEquals(UpdateOutcome.UpToDate, recordedOutcome)
        assertEquals(1000L, prefs.storage["ytdlp_last_check_ms"])
    }

    @Test
    fun skipsWithin24h() = runTest {
        val lastCheck = 5000L
        prefs.storage["ytdlp_last_check_ms"] = lastCheck
        currentTime = lastCheck + (12 * 60 * 60 * 1000L) // 12 hours later

        val checker = createChecker()
        val ran = checker.runIfDue()

        assertFalse(ran)
        assertFalse(updateCalled)
        assertEquals(null, recordedOutcome)
        assertEquals(lastCheck, prefs.storage["ytdlp_last_check_ms"])
    }

    @Test
    fun runsAfter24h() = runTest {
        val lastCheck = 5000L
        prefs.storage["ytdlp_last_check_ms"] = lastCheck
        currentTime = lastCheck + YtDlpDailyCheck.CHECK_INTERVAL_MS

        val checker = createChecker()
        val ran = checker.runIfDue()

        assertTrue(ran)
        assertTrue(updateCalled)
        assertEquals(UpdateOutcome.UpToDate, recordedOutcome)
        assertEquals(currentTime, prefs.storage["ytdlp_last_check_ms"])
    }

    @Test
    fun recordsTimeOnFailure() = runTest {
        currentTime = 1000L

        val checker = YtDlpDailyCheck(
            prefs = prefs,
            update = { throw RuntimeException("Network error") },
            record = { recordedOutcome = it },
            now = { currentTime },
            networkAllowed = { true }
        )

        val ran = checker.runIfDue()

        assertTrue(ran)
        assertTrue(recordedOutcome is UpdateOutcome.Failed)
        assertEquals("Network error", (recordedOutcome as UpdateOutcome.Failed).reason)
        assertEquals(1000L, prefs.storage["ytdlp_last_check_ms"])
    }

    @Test
    fun skipsWhenNetworkNotAllowed() = runTest {
        currentTime = 1000L
        networkAllowed = false

        val checker = createChecker()
        val ran = checker.runIfDue()

        assertFalse(ran)
        assertFalse(updateCalled)
        assertEquals(null, recordedOutcome)
        assertFalse(prefs.storage.containsKey("ytdlp_last_check_ms"))
    }

    @Test
    fun skipsWithoutRecordingWhileDownloadRunning() = runTest {
        currentTime = 1000L
        downloadsRunning = true

        val ran = createChecker().runIfDue()

        assertFalse(ran)
        assertFalse(updateCalled)
        assertEquals(null, recordedOutcome)
        assertFalse(prefs.storage.containsKey("ytdlp_last_check_ms"))
    }

    @Test
    fun runsOnceDownloadsFinish() = runTest {
        currentTime = 1000L
        downloadsRunning = true
        val checker = createChecker()
        assertFalse(checker.runIfDue())

        downloadsRunning = false
        currentTime = 2000L

        assertTrue(checker.runIfDue())
        assertTrue(updateCalled)
        assertEquals(2000L, prefs.storage["ytdlp_last_check_ms"])
    }

    private class FakePrefs : SharedPreferences {
        val storage = mutableMapOf<String, Any>()

        override fun getLong(key: String, defValue: Long): Long = storage[key] as? Long ?: defValue
        override fun edit(): SharedPreferences.Editor = FakeEditor(storage)

        override fun getAll(): MutableMap<String, *> = storage
        override fun getString(key: String?, defValue: String?): String? = defValue
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? = defValues
        override fun getInt(key: String?, defValue: Int): Int = defValue
        override fun getFloat(key: String?, defValue: Float): Float = defValue
        override fun getBoolean(key: String?, defValue: Boolean): Boolean = defValue
        override fun contains(key: String?): Boolean = false
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
    }

    private class FakeEditor(private val storage: MutableMap<String, Any>) : SharedPreferences.Editor {
        override fun putLong(key: String, value: Long): SharedPreferences.Editor {
            storage[key] = value
            return this
        }

        override fun apply() {}

        override fun putString(key: String?, value: String?): SharedPreferences.Editor = this
        override fun putStringSet(key: String?, values: MutableSet<String>?): SharedPreferences.Editor = this
        override fun putInt(key: String?, value: Int): SharedPreferences.Editor = this
        override fun putFloat(key: String?, value: Float): SharedPreferences.Editor = this
        override fun putBoolean(key: String?, value: Boolean): SharedPreferences.Editor = this
        override fun remove(key: String?): SharedPreferences.Editor = this
        override fun clear(): SharedPreferences.Editor = this
        override fun commit(): Boolean = true
    }
}
