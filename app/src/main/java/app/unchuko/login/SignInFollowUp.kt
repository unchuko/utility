package app.unchuko.login

import app.unchuko.nav.Login

/**
 * What happens once a [Login] route's sign-in is saved (LoginScreen's "Done" stored cookies in the vault):
 * - [Login.resumeUrl] set (from the share sheet): reopen the format sheet for that link, which re-fetches with the
 *   new cookies and is told it follows a sign-in (so a second NeedsLogin says so instead of looping).
 * - [Login.retryTaskId] > 0 (from a failed Downloads row): retry that download (DownloadQueue.retry only requeues
 *   a Failed task, so a repeat is a no-op).
 * - neither: nothing (sign-in from Settings etc.).
 *
 * Runs at most once per instance (one per back-stack entry): a second "Done" can't open a second sheet or retry
 * twice. Cancel / Back never calls [onSignedIn], so the screen just closes as before.
 */
class SignInFollowUp(
    private val route: Login,
    private val openSheet: (url: String) -> Unit,
    private val retryDownload: (taskId: Long) -> Unit,
) {
    private var done = false

    fun onSignedIn() {
        if (done) return
        done = true
        val url = route.resumeUrl
        when {
            url != null -> openSheet(url)
            route.retryTaskId > 0 -> retryDownload(route.retryTaskId)
        }
    }
}
