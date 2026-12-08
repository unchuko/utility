package app.unchuko

import android.content.Intent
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
        vm.load(shared)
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
                        onSignIn = { key -> openMain("${MainActivity.ROUTE_LOGIN_PREFIX}$key") },
                        onImportCookies = { openMain(MainActivity.ROUTE_IMPORT_COOKIES) },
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

    private fun openMain(route: String) {
        startActivity(
            Intent(this, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_ROUTE, route)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        )
        finish()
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
