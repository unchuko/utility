package app.unchuko.login

/**
 * Converts cookies into Netscape cookie-file lines (what yt-dlp's `--cookies` reads).
 * Contents are secrets: nothing here logs, and callers must not log the results either.
 */
object CookieImporter {
    /** WebView's getCookie() has no expiry; captured cookies are written as valid for 180 days. */
    const val WEBVIEW_COOKIE_TTL_SEC = 180L * 24 * 60 * 60

    /**
     * [cookieHeader] is `CookieManager.getCookie()` output ("a=1; b=2"). Each cookie becomes
     * `.<domain>\tTRUE\t/\tTRUE\t<expiry>\t<name>\t<value>`. Entries without a name, or with a tab/CR/LF
     * anywhere (which would break or inject lines), are dropped.
     */
    fun fromWebView(cookieHeader: String, domain: String, nowSec: Long): String {
        val d = domain.trim().lowercase().removePrefix(".")
        val expiry = nowSec + WEBVIEW_COOKIE_TTL_SEC
        return cookieHeader.split(';')
            .map { it.trim() }
            .filter { it.isNotEmpty() && it.none(::isBreaking) }
            .mapNotNull { pair ->
                val eq = pair.indexOf('=')
                if (eq <= 0) return@mapNotNull null
                val name = pair.substring(0, eq).trim()
                val value = pair.substring(eq + 1).trim()
                if (name.isEmpty() || name.any { it == ' ' }) null else ".$d\tTRUE\t/\tTRUE\t$expiry\t$name\t$value"
            }
            .joinToString("\n")
    }

    /**
     * Splits a Netscape cookie file into site key → lines (original lines kept, including `#HttpOnly_`).
     * The key is the cookie's domain with a leading dot and `www.`/`m.` stripped (matching how downloads look
     * cookies up by site). Comments, blanks and malformed lines are skipped.
     */
    fun fromNetscapeFile(text: String): Map<String, String> {
        val out = LinkedHashMap<String, MutableList<String>>()
        for (raw in text.lineSequence()) {
            val line = raw.trimEnd('\r', '\n')
            if (line.isBlank()) continue
            val body = when {
                line.startsWith(HTTP_ONLY) -> line.removePrefix(HTTP_ONLY)
                line.startsWith("#") -> continue
                else -> line
            }
            val f = body.split('\t')
            if (f.size != 7) continue
            if (f[1] != "TRUE" && f[1] != "FALSE") continue
            if (f[3] != "TRUE" && f[3] != "FALSE") continue
            if (f[4].toLongOrNull() == null || f[5].isEmpty() || !f[2].startsWith("/")) continue
            val key = siteKeyFor(f[0]) ?: continue
            out.getOrPut(key) { mutableListOf() } += line
        }
        return out.mapValues { it.value.joinToString("\n") }
    }

    private const val HTTP_ONLY = "#HttpOnly_"

    private fun isBreaking(c: Char) = c == '\t' || c == '\n' || c == '\r'

    private fun siteKeyFor(cookieDomain: String): String? {
        val raw = cookieDomain.trim().lowercase().removePrefix(".")
        if (raw.isEmpty() || !raw.all { it.isLetterOrDigit() || it == '.' || it == '-' }) return null
        val h = app.unchuko.engine.siteKey("https://$raw/")
        val valid = h.isNotEmpty() && '.' in h && h.all { it.isLetterOrDigit() || it == '.' || it == '-' }
        return h.takeIf { valid }
    }
}
