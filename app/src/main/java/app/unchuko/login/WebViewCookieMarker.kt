package app.unchuko.login

import android.content.Context
import java.io.File
import java.io.IOException

/**
 * Tracks whether WebView's (unencrypted) cookie jar may hold sign-in cookies, so app start only loads the WebView
 * provider (slow, and tens of MB) when there is something to wipe.
 *
 * [markUsed] runs right before the sign-in WebView is created; [wipeIfNeeded] runs at app start and deletes the
 * marker only after a successful wipe. A process killed mid-login keeps the marker, so the jar is still wiped by
 * the next start at the latest. The login screen also wipes on exit but leaves the marker: a late Set-Cookie from a
 * request still in flight is then caught by the next start too.
 */
internal object WebViewCookieMarker {
    /** Present while the jar may hold cookies. */
    private const val MARKER = "webview-login-used"

    /**
     * Written after the first marker-based start-up wipe. Until it exists the jar is wiped unconditionally: a
     * version that wiped on every start never wrote the marker, so a login killed under it left none.
     */
    private const val ADOPTED = "webview-marker-adopted"

    /**
     * Set once this process creates a sign-in WebView (main thread). The start-up wipe then does nothing: the
     * screen already wiped before creating it, and deleting the marker now would lose it for a login still open.
     */
    @Volatile
    internal var loginStartedInProcess = false

    fun dir(context: Context): File = context.noBackupFilesDir

    /** Records that the sign-in WebView is about to exist. Throws [IOException] if the marker can't be written. */
    fun markUsed(dir: File) {
        loginStartedInProcess = true
        val marker = File(dir, MARKER)
        if (marker.exists()) return
        dir.mkdirs()
        if (!marker.createNewFile() && !marker.exists()) throw IOException("Couldn't write ${marker.name}")
    }

    /**
     * Calls [wipe] only if the jar may hold cookies. [wipe] reports completion through its callback (cookie removal
     * is asynchronous); the marker is deleted only after it reports success. A failed or throwing [wipe] keeps the
     * marker, so the next start retries. Returns true if [wipe] was started.
     */
    fun wipeIfNeeded(dir: File, wipe: (onDone: (success: Boolean) -> Unit) -> Unit): Boolean {
        if (loginStartedInProcess) return false
        val marker = File(dir, MARKER)
        val adopted = File(dir, ADOPTED)
        if (!marker.exists() && adopted.exists()) return false
        wipe { success ->
            // A login opened while the wipe ran owns the marker now.
            if (success && !loginStartedInProcess) {
                runCatching { if (!adopted.exists()) adopted.createNewFile() }
                marker.delete()
            }
        }
        return true
    }
}
