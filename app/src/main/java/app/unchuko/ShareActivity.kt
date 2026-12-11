package app.unchuko

import android.content.Context
import android.content.Intent
import app.unchuko.engine.extractFirstUrl
import app.unchuko.nav.sanitizeResumeUrl
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import app.unchuko.data.settings.SettingsStore
import app.unchuko.design.UnchukoTheme
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import app.unchuko.lock.secureWindowWhileLockEnabled
import app.unchuko.sheet.FormatSheet
import app.unchuko.sheet.FormatSheetViewModel
import app.unchuko.sheet.SheetActions
import org.koin.android.ext.android.inject
import org.koin.androidx.viewmodel.ext.android.viewModel

/**
 * Share target. Shows the format sheet over the app the link came from (translucent theme); closing the
 * sheet finishes the activity. The sheet slides itself away first (USheet dismiss), so the window closes with no
 * animation of its own. Download enqueues before the sheet starts to slide.
 *
 * Not behind the app lock (Ruling: may queue downloads while locked): it shows only the shared link's formats
 * and never library content. Its window is FLAG_SECURE while the lock is on, like the main activity.
 */
class ShareActivity : ComponentActivity() {
    private val vm: FormatSheetViewModel by viewModel()
    private val settings: SettingsStore by inject()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 34) overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
        secureWindowWhileLockEnabled(settings.lock)
        val shared = sharedText(intent)
        if (shared == null) {
            finish()
            return
        }
        // The intent (and so the link and the after-sign-in flag) is kept across rotation and process death;
        // load() with the same text is a no-op on the retained ViewModel, so a rotation never re-fetches.
        vm.load(shared, afterSignIn = intent.getBooleanExtra(EXTRA_AFTER_SIGN_IN, false))
        val themeState = settings.theme.stateIn(lifecycleScope, SharingStarted.Eagerly, null)
        setContent {
            // The sheet waits for the saved theme (null until loaded) so it never flashes the default one.
            val loaded by themeState.collectAsStateWithLifecycle()
            val theme = loaded ?: return@setContent
            UnchukoTheme(mode = theme.mode, accent = theme.accent, highContrast = theme.highContrast) {
                FormatSheet(
                    vm,
                    SheetActions(
                        onClose = ::close,
                        onQueued = ::close,
                        // Sign-in carries the link, so a successful sign-in reopens this sheet for it (re-fetched).
                        onSignIn = { key -> openMain(signInIntent(this@ShareActivity, key, shared)) },
                        onImportCookies = {
                            openMain(Intent(this@ShareActivity, MainActivity::class.java).putExtra(MainActivity.EXTRA_ROUTE, MainActivity.ROUTE_IMPORT_COOKIES))
                        },
                    ),
                )
            }
        }
    }

    /** The sheet has already slid down: finish without a second, window-level exit animation. */
    private fun close() {
        if (!finishesOnSheetClose(isFinishing, isChangingConfigurations)) return
        finish()
        if (Build.VERSION.SDK_INT < 34) {
            @Suppress("DEPRECATION")
            overridePendingTransition(0, 0)
        }
    }

    private fun openMain(intent: Intent) {
        startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
        finish()
    }

    companion object {
        /** Set when the sheet is reopened right after a sign-in (a NeedsLogin then says so, see FormatSheetViewModel). */
        const val EXTRA_AFTER_SIGN_IN = "after_sign_in"
    }

    private fun sharedText(intent: Intent?): String? = when (intent?.action) {
        Intent.ACTION_SEND -> intent.getStringExtra(Intent.EXTRA_TEXT) ?: intent.getStringExtra(Intent.EXTRA_SUBJECT)
        Intent.ACTION_VIEW -> intent.dataString
        else -> null
    }?.takeIf { it.isNotBlank() }
}

/**
 * Whether the sheet closing should finish the share activity. Not when it is already finishing, and not during a
 * configuration change: a rotation mid-slide cancels the slide and closes the old sheet, but the activity is being
 * recreated, not left (anything queued is already enqueued).
 */
internal fun finishesOnSheetClose(isFinishing: Boolean, isChangingConfigurations: Boolean): Boolean =
    !isFinishing && !isChangingConfigurations

/**
 * MainActivity on the Login route for [siteKey], carrying the shared link to resume once signed in. The link gets the
 * same check as the receiving side ([sanitizeResumeUrl]): one that fails it (e.g. over [app.unchuko.nav.MAX_RESUME_URL])
 * is left out, so sign-in still opens and simply doesn't resume.
 */
internal fun signInIntent(context: Context, siteKey: String, sharedText: String): Intent =
    Intent(context, MainActivity::class.java)
        .putExtra(MainActivity.EXTRA_ROUTE, "${MainActivity.ROUTE_LOGIN_PREFIX}$siteKey")
        .apply { extractFirstUrl(sharedText)?.let(::sanitizeResumeUrl)?.let { putExtra(MainActivity.EXTRA_RESUME_URL, it) } }
