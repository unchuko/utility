package app.unchuko.update

import android.content.SharedPreferences
import app.unchuko.engine.UpdateOutcome

class YtDlpDailyCheck(
    private val prefs: SharedPreferences,
    private val update: suspend () -> UpdateOutcome,
    private val record: (UpdateOutcome) -> Unit,
    private val now: () -> Long,
    private val networkAllowed: suspend () -> Boolean,
    /** A download worker is running: skip without recording the time, so the next launch tries again. */
    private val downloadsRunning: suspend () -> Boolean = { false }
) {
    companion object {
        const val CHECK_INTERVAL_MS = 24 * 60 * 60 * 1000L
        private const val PREF_KEY = "ytdlp_last_check_ms"
    }

    suspend fun runIfDue(): Boolean {
        val lastCheck = prefs.getLong(PREF_KEY, 0L)
        val currentTime = now()

        if (lastCheck != 0L && currentTime - lastCheck < CHECK_INTERVAL_MS) {
            return false
        }

        if (!networkAllowed()) {
            return false
        }

        if (downloadsRunning()) {
            return false
        }

        val outcome = try {
            update()
        } catch (e: Exception) {
            UpdateOutcome.Failed(e.message ?: "Unknown error")
        }

        prefs.edit().putLong(PREF_KEY, currentTime).apply()
        record(outcome)

        return true
    }
}
