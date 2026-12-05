package app.unchuko.update

import app.unchuko.engine.UpdateOutcome
import app.unchuko.settings.YtDlpStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import kotlinx.coroutines.test.runTest
import org.junit.Test

class YtDlpCheckRecordTest {
    @Test
    fun encodeDecodeRoundTrips() {
        listOf(
            YtDlpCheckRecord(1L, UpdateOutcome.UpToDate),
            YtDlpCheckRecord(2L, UpdateOutcome.Updated("2026.11.23")),
            YtDlpCheckRecord(3L, UpdateOutcome.Failed("Update failed: a|b")),
        ).forEach { assertEquals(it, YtDlpCheckRecord.decode(it.encode())) }
    }

    @Test
    fun badInputDecodesToNull() {
        assertNull(YtDlpCheckRecord.decode(null))
        assertNull(YtDlpCheckRecord.decode("garbage"))
        assertNull(YtDlpCheckRecord.decode("X|1|"))
        assertNull(YtDlpCheckRecord.decode("U|notanumber|"))
        assertNull(YtDlpCheckRecord.decode("N|1|"))
    }

    @Test
    fun statusIgnoresAnOlderResult() {
        val prefs = FakePrefs()
        val status = YtDlpStatus(prefs)
        status.record(UpdateOutcome.Updated("2026.11.23"), atMs = 2000L)
        status.record(UpdateOutcome.UpToDate, atMs = 1000L) // a slower check that started earlier
        assertEquals(YtDlpCheckRecord(2000L, UpdateOutcome.Updated("2026.11.23")), status.lastCheck.value)
        assertEquals(YtDlpCheckRecord(2000L, UpdateOutcome.Updated("2026.11.23")), YtDlpStatus(prefs).lastCheck.value)
        status.record(UpdateOutcome.UpToDate, atMs = 3000L)
        assertEquals(UpdateOutcome.UpToDate, status.lastCheck.value?.outcome)
    }

    @Test
    fun recordCheckStampsTheStartTime() = runTest {
        var clock = 1000L
        val status = YtDlpStatus(FakePrefs()) { clock }
        status.recordCheck { clock = 5000L; UpdateOutcome.UpToDate }
        assertEquals(YtDlpCheckRecord(1000L, UpdateOutcome.UpToDate), status.lastCheck.value)
    }

    @Test
    fun recordCheckDropsASlowerCheckThatStartedEarlier() = runTest {
        var clock = 1000L
        val status = YtDlpStatus(FakePrefs()) { clock }
        // Slow check starts at 1000; a faster one starts at 2000 and finishes first.
        status.recordCheck {
            clock = 2000L
            status.recordCheck { clock = 3000L; UpdateOutcome.Updated("2026.11.23") }
            UpdateOutcome.UpToDate
        }
        assertEquals(YtDlpCheckRecord(2000L, UpdateOutcome.Updated("2026.11.23")), status.lastCheck.value)
    }

    @Test
    fun periodicWorkWaitsBeforeItsFirstRun() {
        assertEquals(12L, YtDlpCheckScheduler.PERIODIC_INITIAL_DELAY_HOURS)
    }

    @Test
    fun statusPersistsAcrossInstances() {
        val prefs = FakePrefs()
        YtDlpStatus(prefs) { 1000L }.record(UpdateOutcome.Updated("2026.11.23"))
        // A new process reads what the previous one recorded.
        assertEquals(YtDlpCheckRecord(1000L, UpdateOutcome.Updated("2026.11.23")), YtDlpStatus(prefs).lastCheck.value)
    }

    @Test
    fun labels() {
        val min = 60_000L
        assertEquals("Last checked just now · Up to date", lastCheckedLabel(YtDlpCheckRecord(0, UpdateOutcome.UpToDate), 10))
        assertEquals("Last checked 5 min ago · Updated to 2026.11.23",
            lastCheckedLabel(YtDlpCheckRecord(0, UpdateOutcome.Updated("2026.11.23")), 5 * min))
        assertEquals("Last checked 3 h ago · Failed: timeout",
            lastCheckedLabel(YtDlpCheckRecord(0, UpdateOutcome.Failed("Update failed: timeout")), 3 * 60 * min))
        assertEquals("2 d ago", agoLabel(0, 49 * 60 * min))
    }

    @Test
    fun updatedMessage() {
        assertEquals("yt-dlp updated to 2026.11.23", YtDlpUpdateNotifier.updatedMessage("2026.11.23"))
    }
}
