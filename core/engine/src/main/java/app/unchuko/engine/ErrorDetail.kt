package app.unchuko.engine

/**
 * Short, redacted technical text for a failed download: logged, and stored on the task for the
 * "Technical details" section. Never contains cookie values, auth tokens or signed query strings.
 */
object ErrorDetail {
    const val MAX_LINES = 20
    /** Stored cap (characters, ~2 KB). The end is kept: yt-dlp prints the real error last. */
    const val MAX_CHARS = 2048
    private const val REDACTED = "<redacted>"

    /** yt-dlp stderr for an [EngineFailure], else the exception type and message. */
    fun describe(error: Throwable): String = when (error) {
        is EngineFailure -> error.raw
        else -> listOfNotNull(error::class.simpleName, error.message).joinToString(": ")
    }

    /** Tail ([MAX_LINES]) → redact → cap ([MAX_CHARS]). */
    fun of(error: Throwable): String = format(describe(error))

    fun format(raw: String): String = cap(redact(tail(raw)))

    fun tail(text: String, lines: Int = MAX_LINES): String =
        text.trimEnd().lines().takeLast(lines).joinToString("\n")

    fun cap(text: String, max: Int = MAX_CHARS): String =
        if (text.length <= max) text else "…" + text.takeLast(max - 1)

    // Netscape cookie-file line: domain \t TRUE/FALSE \t path \t TRUE/FALSE \t expiry \t name \t value.
    private val COOKIE_FILE_LINE =
        Regex("(?im)^[^\\t\\n]*\\t(?:TRUE|FALSE)\\t[^\\t\\n]*\\t(?:TRUE|FALSE)\\t-?\\d+\\t[^\\t\\n]*\\t[^\\n]*$")
    private val COOKIE_HEADER = Regex("(?i)\\b(set-cookie|cookie)(\\s*[:=]\\s*)[^\\n]*")
    private val AUTH_HEADER = Regex("(?i)\\b(authorization|proxy-authorization)(\\s*[:=]\\s*)[^\\n]*")
    private val BEARER = Regex("(?i)\\bbearer\\s+[A-Za-z0-9._~+/=-]+")
    private val SECRET_PAIR = Regex(
        "(?i)\\b(access_token|refresh_token|id_token|token|api_?key|key|sig|signature|lsig|pot|po_token|" +
            "visitor_data|session_?id|sessionid|sid|sapisid|csrf_?token|xsrf_?token|password|passwd|secret)" +
            // Optional closing quote: JSON keys ("token": "…") as well as token=… pairs.
            "([\"']?\\s*[:=]\\s*)(\"[^\"]*\"|'[^']*'|[^\\s&\"',;}]+)"
    )
    private val URL_WITH_QUERY = Regex("(https?://[^\\s?#\"'<>]+)\\?([^\\s#\"'<>]*)")
    private val SENSITIVE_QUERY_KEYS = setOf(
        "sig", "signature", "lsig", "sparams", "expire", "token", "key", "pot", "n", "ei", "ip", "ipbits",
        "policy", "key-pair-id", "x-amz-signature", "x-amz-credential", "x-amz-security-token", "hdnts", "hdnea",
        "access_token", "auth", "jwt", "secret", "session",
    )
    /** Long opaque runs (tokens, visitor data, base64 blobs) with no path separators. */
    private val OPAQUE = Regex("(?<![A-Za-z0-9_/-])[A-Za-z0-9_-]{48,}={0,2}(?![A-Za-z0-9_/-])")

    fun redact(text: String): String {
        var s = COOKIE_FILE_LINE.replace(text, "<cookie line $REDACTED>")
        s = COOKIE_HEADER.replace(s) { "${it.groupValues[1]}${it.groupValues[2]}$REDACTED" }
        s = AUTH_HEADER.replace(s) { "${it.groupValues[1]}${it.groupValues[2]}$REDACTED" }
        s = BEARER.replace(s, "Bearer $REDACTED")
        s = URL_WITH_QUERY.replace(s) { m ->
            val keys = m.groupValues[2].split('&').map { it.substringBefore('=').lowercase() }
            val signed = keys.any { it in SENSITIVE_QUERY_KEYS || it.startsWith("x-amz-") } || m.groupValues[2].length > 200
            if (signed) "${m.groupValues[1]}?$REDACTED" else m.value
        }
        s = SECRET_PAIR.replace(s) { "${it.groupValues[1]}${it.groupValues[2]}$REDACTED" }
        s = OPAQUE.replace(s, REDACTED)
        return s
    }
}
