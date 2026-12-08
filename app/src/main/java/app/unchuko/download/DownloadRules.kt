package app.unchuko.download

import app.unchuko.data.settings.DownloadSettings

/**
 * Which of the Wi-Fi only / While charging rules is on in settings and *known* to be unmet right now. Unknown
 * (null) device state never counts, so it never holds a download back. One meaning everywhere: the watcher,
 * the worker's start gate, and the "Waiting for …" line on Queued rows.
 */
data class UnmetRules(val charging: Boolean, val wifi: Boolean) {
    val any get() = charging || wifi

    /** For log lines. */
    val kind get() = when {
        charging && wifi -> "charging+wifi"
        charging -> "charging"
        wifi -> "wifi"
        else -> "none"
    }

    /** The Queued row's line while it waits for this; null if nothing is unmet. */
    val waitingLine: String? get() = when {
        charging && wifi -> "Waiting for Wi-Fi and charging"
        wifi -> "Waiting for Wi-Fi"
        charging -> "Waiting for charging"
        else -> null
    }

    companion object {
        val None = UnmetRules(charging = false, wifi = false)

        fun of(s: DownloadSettings, now: DeviceConditions) = UnmetRules(
            charging = s.whileChargingOnly && now.pluggedIn == false,
            wifi = s.wifiOnly && now.unmetered == false,
        )
    }
}
