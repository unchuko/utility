package app.unchuko.update

import app.unchuko.engine.UpdateOutcome

/** Last yt-dlp check (automatic or manual), persisted so Settings shows it after a restart. */
data class YtDlpCheckRecord(val atMs: Long, val outcome: UpdateOutcome) {
    /** "U|<ms>|", "N|<ms>|<version>", "F|<ms>|<reason>". */
    fun encode(): String = when (outcome) {
        UpdateOutcome.UpToDate -> "U|$atMs|"
        is UpdateOutcome.Updated -> "N|$atMs|${outcome.version}"
        is UpdateOutcome.Failed -> "F|$atMs|${outcome.reason}"
    }

    companion object {
        fun decode(raw: String?): YtDlpCheckRecord? {
            if (raw == null) return null
            val parts = raw.split('|', limit = 3)
            if (parts.size != 3) return null
            val at = parts[1].toLongOrNull() ?: return null
            val outcome = when (parts[0]) {
                "U" -> UpdateOutcome.UpToDate
                "N" -> UpdateOutcome.Updated(parts[2].ifEmpty { return null })
                "F" -> UpdateOutcome.Failed(parts[2])
                else -> return null
            }
            return YtDlpCheckRecord(at, outcome)
        }
    }
}

/** "just now", "5 min ago", "3 h ago", "2 d ago". */
fun agoLabel(atMs: Long, now: Long): String {
    val diff = (now - atMs).coerceAtLeast(0L)
    val min = diff / 60_000L
    return when {
        min < 1 -> "just now"
        min < 60 -> "$min min ago"
        min < 24 * 60 -> "${min / 60} h ago"
        else -> "${min / (24 * 60)} d ago"
    }
}

/** "Last checked 5 min ago · Up to date" / "· Updated to X" / "· Failed: reason". */
fun lastCheckedLabel(record: YtDlpCheckRecord, now: Long): String {
    val result = when (val o = record.outcome) {
        UpdateOutcome.UpToDate -> "Up to date"
        is UpdateOutcome.Updated -> "Updated to ${o.version}"
        is UpdateOutcome.Failed -> "Failed: " + o.reason.removePrefix("Update failed: ")
    }
    return "Last checked ${agoLabel(record.atMs, now)} · $result"
}
