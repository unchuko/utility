package app.unchuko.music

data class LyricLine(val timeMs: Long, val text: String)

/** Synced .lrc lyrics: `[mm:ss.xx]text`, several time tags per line; metadata tags (`[ar:…]`) are dropped. */
object LrcParser {
    private val timeTag = Regex("""\[(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?]""")

    fun parse(text: String): List<LyricLine> = text.lineSequence().flatMap { raw ->
        val line = raw.trim()
        val times = mutableListOf<Long>()
        var rest = line
        while (true) {
            val m = timeTag.matchAt(rest, 0) ?: break
            val (min, sec, frac) = m.destructured
            val fracMs = when (frac.length) {
                0 -> 0L
                1 -> frac.toLong() * 100
                2 -> frac.toLong() * 10
                else -> frac.toLong()
            }
            times += min.toLong() * 60_000 + sec.toLong() * 1_000 + fracMs
            rest = rest.substring(m.range.last + 1)
        }
        val lyric = rest.trim()
        times.map { LyricLine(it, lyric) }.asSequence()
    }.sortedBy { it.timeMs }.toList()

    /** Index of the line active at [positionMs], or -1 before the first line. */
    fun activeIndex(lines: List<LyricLine>, positionMs: Long): Int = lines.indexOfLast { it.timeMs <= positionMs }
}
