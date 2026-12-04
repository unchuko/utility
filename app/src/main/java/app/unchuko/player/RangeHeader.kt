package app.unchuko.player

/** HTTP `Range: bytes=…` for a single range (the only form media elements send). */
object RangeHeader {
    private val single = Regex("""^\s*bytes\s*=\s*(\d*)\s*-\s*(\d*)\s*$""", RegexOption.IGNORE_CASE)
    private val multi = Regex("""^\s*bytes\s*=.*,.*$""", RegexOption.IGNORE_CASE)

    sealed interface Result {
        /** No header: serve the whole body with 200. */
        data object Absent : Result
        /** Multi-range: allowed by RFC 9110 to be ignored → 200 with the whole body. */
        data object Ignored : Result
        /** Malformed, unsatisfiable or overflowing → 416. */
        data object Invalid : Result
        data class Valid(val range: LongRange) : Result
    }

    fun classify(header: String?, totalBytes: Long): Result {
        if (header.isNullOrBlank()) return Result.Absent
        if (multi.matches(header)) return Result.Ignored
        val m = single.matchEntire(header) ?: return Result.Invalid
        val (a, b) = m.destructured
        // Digits present but not representable (overflow) are invalid, never "absent".
        val start = if (a.isEmpty()) null else a.toLongOrNull() ?: return Result.Invalid
        val end = if (b.isEmpty()) null else b.toLongOrNull() ?: return Result.Invalid
        if (totalBytes <= 0) return Result.Invalid
        val last = totalBytes - 1
        val range = when {
            start == null && end == null -> null
            start == null -> if (end!! <= 0) null else maxOf(0, totalBytes - end)..last // suffix: last n bytes
            start > last -> null
            end == null -> start..last
            end < start -> null
            else -> start..minOf(end, last)
        }
        return range?.let { Result.Valid(it) } ?: Result.Invalid
    }

    /** `bytes=a-b`, `bytes=a-`, `bytes=-n` → inclusive byte range clamped to [totalBytes]; null if absent/invalid. */
    fun parse(header: String?, totalBytes: Long): LongRange? =
        (classify(header, totalBytes) as? Result.Valid)?.range
}
