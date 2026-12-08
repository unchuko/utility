package app.unchuko.about

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import app.unchuko.BuildConfig
import app.unchuko.design.UnchukoTheme
import app.unchuko.design.components.UButton
import app.unchuko.design.components.UButtonStyle
import app.unchuko.design.components.UGroup
import app.unchuko.design.components.UListRow
import app.unchuko.design.components.USeparator
import app.unchuko.design.components.USheet
import app.unchuko.onboarding.TipsController
import app.unchuko.settings.SettingsSubScreen
import app.unchuko.update.Release
import app.unchuko.update.UpdateChecker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject
import java.io.IOException
import java.security.MessageDigest

/** Plain-language list of everywhere the app connects (Global Constraints, Ruling R10). */
val NETWORK_DESTINATIONS = listOf(
    "Video sites you download from (via yt-dlp)",
    "GitHub — app & yt-dlp updates (api.github.com, github.com, objects.githubusercontent.com, release-assets.githubusercontent.com)",
    "Nothing else — no analytics, ads or tracking.",
)

fun sourceCodeUrl(owner: String = BuildConfig.GITHUB_OWNER, repo: String = BuildConfig.GITHUB_REPO) = "https://github.com/$owner/$repo"

/** "AA:BB:…" upper-case hex. */
fun formatFingerprint(bytes: ByteArray): String = bytes.joinToString(":") { "%02X".format(it) }

/** SHA-256 of each certificate the installed APK is signed with (read at runtime). */
@Suppress("DEPRECATION")
fun signingCertificateSha256(context: Context): List<String> {
    val pm = context.packageManager
    val certs = try {
        if (Build.VERSION.SDK_INT >= 28) {
            val info = pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
            val signing = info.signingInfo ?: return emptyList()
            // Rotated keys: the history lists the oldest first; the current certificate is last.
            if (signing.hasMultipleSigners()) signing.apkContentsSigners.toList()
            else listOfNotNull(signing.signingCertificateHistory?.lastOrNull())
        } else {
            pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES).signatures?.toList()
        }
    } catch (e: PackageManager.NameNotFoundException) {
        null
    } ?: return emptyList()
    val digest = MessageDigest.getInstance("SHA-256")
    return certs.map { formatFingerprint(digest.digest(it.toByteArray())) }
}

private sealed interface UpdateUi {
    data object Idle : UpdateUi
    data object Checking : UpdateUi
    data class Available(val release: Release) : UpdateUi
    data object Latest : UpdateUi
    data object Failed : UpdateUi
}

/** Settings → About. */
@Composable
fun AboutScreen(onBack: () -> Unit, onShowTips: () -> Unit = {}) {
    val context = LocalContext.current
    val checker = koinInject<UpdateChecker>()
    val tips = koinInject<TipsController>()
    val scope = rememberCoroutineScope()
    val colors = UnchukoTheme.colors
    var update by remember { mutableStateOf<UpdateUi>(UpdateUi.Idle) }
    var license by remember { mutableStateOf(false) }
    val fingerprint by produceState<String?>(null, context) {
        value = withContext(Dispatchers.IO) { signingCertificateSha256(context).joinToString("\n").ifEmpty { "Unavailable" } }
    }

    SettingsSubScreen("About", onBack, backLabel = "Settings") {
        UGroup {
            UListRow("Version", value = BuildConfig.VERSION_NAME)
            USeparator()
            UListRow("License", value = "GPL-3.0", onClick = { license = true })
            USeparator()
            UListRow("Source code", onClick = { openUrl(context, sourceCodeUrl()) })
            USeparator()
            // Replays the spotlight tips on Home.
            UListRow("Show tips again", onClick = {
                scope.launch {
                    tips.replay()
                    onShowTips()
                }
            })
        }
        UGroup(label = "SIGNING CERTIFICATE (SHA-256)",
            footer = "Compare this with the fingerprint published with each release.") {
            Text(
                fingerprint ?: "…",
                style = UnchukoTheme.type.footnote.copy(fontFamily = FontFamily.Monospace),
                color = colors.label,
                modifier = Modifier.padding(16.dp),
            )
        }
        UGroup(label = "NETWORK DESTINATIONS") {
            NETWORK_DESTINATIONS.forEachIndexed { i, line ->
                if (i > 0) USeparator()
                Text(line, style = UnchukoTheme.type.subhead, color = colors.label,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp))
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            UButton(
                if (update == UpdateUi.Checking) "Checking…" else "Check for updates",
                onClick = {
                    update = UpdateUi.Checking
                    scope.launch {
                        val release = checker.latest()
                        update = when {
                            release == null -> UpdateUi.Failed
                            checker.isUpdate(release) -> UpdateUi.Available(release)
                            else -> UpdateUi.Latest
                        }
                    }
                },
                style = UButtonStyle.Tinted,
                enabled = update != UpdateUi.Checking,
                modifier = Modifier.fillMaxWidth(),
            )
            when (val u = update) {
                is UpdateUi.Available -> {
                    Text("Version ${u.release.version} is available", style = UnchukoTheme.type.subhead,
                        color = colors.label, modifier = Modifier.padding(horizontal = 16.dp))
                    UButton("Open release page", onClick = { openUrl(context, u.release.url) },
                        style = UButtonStyle.Primary, modifier = Modifier.fillMaxWidth())
                }
                UpdateUi.Latest -> Text("You're on the latest version", style = UnchukoTheme.type.subhead,
                    color = colors.label2, modifier = Modifier.padding(horizontal = 16.dp))
                UpdateUi.Failed -> Text("Couldn't check for updates", style = UnchukoTheme.type.subhead,
                    color = colors.danger, modifier = Modifier.padding(horizontal = 16.dp))
                else -> Unit
            }
        }
    }

    if (license) {
        val text by produceState("", context) {
            value = withContext(Dispatchers.IO) {
                try {
                    context.assets.open("LICENSE.txt").bufferedReader().use { it.readText() }
                } catch (e: IOException) {
                    "GNU General Public License v3.0 or later — https://www.gnu.org/licenses/gpl-3.0.txt"
                }
            }
        }
        USheet(onDismiss = { license = false }, skipPartiallyExpanded = true) {
            Text(
                text,
                style = UnchukoTheme.type.footnote.copy(fontFamily = FontFamily.Monospace),
                color = colors.label,
                modifier = Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
            )
        }
    }
}

private fun openUrl(context: Context, url: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    } catch (e: ActivityNotFoundException) {
        // No browser installed: nothing to open.
    }
}
