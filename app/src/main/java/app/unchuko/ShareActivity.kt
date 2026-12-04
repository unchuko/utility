package app.unchuko

import android.content.Intent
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
 * sheet finishes the activity.
 *
 * Not behind the app lock (Ruling: may queue downloads while locked): it shows only the shared link's formats
 * and never library content. Its window is FLAG_SECURE while the lock is on, like the main activity.
 */
class ShareActivity : ComponentActivity() {
    private val vm: FormatSheetViewModel by viewModel()
    private val settings: SettingsStore by inject()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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
                        onClose = ::finish,
                        onQueued = ::finish,
                        onSignIn = { key -> openMain("${MainActivity.ROUTE_LOGIN_PREFIX}$key") },
                        onImportCookies = { openMain(MainActivity.ROUTE_IMPORT_COOKIES) },
                    ),
                )
            }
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
