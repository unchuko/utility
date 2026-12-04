package app.unchuko.home

import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import app.unchuko.engine.extractFirstUrl

/**
 * The system clipboard, split so the cheap description check can gate the clip-data read (reading clip
 * data shows a privacy toast on Android 12+). Android only allows either while the app has window focus.
 */
interface ClipboardSource {
    /** [ClipDescription.getTimestamp] of the primary clip if it is text, else null. Does not read clip data. */
    fun textClipTimestamp(): Long?

    /** Reads the primary clip's text (clip data). */
    fun primaryText(): String?
}

class AndroidClipboardSource(private val context: Context) : ClipboardSource {
    private val manager: ClipboardManager? get() = context.getSystemService(ClipboardManager::class.java)

    override fun textClipTimestamp(): Long? = try {
        manager?.primaryClipDescription
            ?.takeIf { it.hasMimeType("text/*") }
            ?.timestamp
    } catch (e: SecurityException) {
        null // background read denied (Android 10+)
    }

    override fun primaryText(): String? = try {
        manager?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()
    } catch (e: SecurityException) {
        null
    }
}

/**
 * Offers a URL from the clipboard at most once per distinct URL (process lifetime, in memory only).
 * A URL that was offered, dismissed or opened is never offered again. Clip data is only read when the
 * clip is text with a timestamp not seen before.
 */
class ClipboardWatcher(private val clipboard: ClipboardSource) {
    private val seen = mutableSetOf<String>()
    private var lastTimestamp: Long? = null
    private var lastFallbackGeneration: Int? = null

    /**
     * @param resumeGeneration the activity resume count. Only used when the platform gives no usable
     *   clip timestamp (≤ 0): the text is then read at most once per resume and the URL set dedupes.
     */
    @Synchronized
    fun candidate(resumeGeneration: Int? = null): String? {
        val timestamp = clipboard.textClipTimestamp() ?: return null
        if (timestamp > 0) {
            if (timestamp == lastTimestamp) return null
            lastTimestamp = timestamp
        } else {
            if (resumeGeneration != null && resumeGeneration == lastFallbackGeneration) return null
            lastFallbackGeneration = resumeGeneration
        }
        val url = clipboard.primaryText()?.let(::extractFirstUrl) ?: return null
        return if (seen.add(url)) url else null
    }

    @Synchronized
    fun dismiss(url: String) {
        seen.add(url)
    }

    @Synchronized
    fun markOpened(url: String) {
        seen.add(url)
    }
}
