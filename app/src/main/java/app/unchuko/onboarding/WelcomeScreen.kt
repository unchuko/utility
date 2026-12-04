package app.unchuko.onboarding

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.unchuko.data.settings.SettingsStore
import app.unchuko.design.UIcons
import app.unchuko.design.UnchukoTheme
import app.unchuko.design.components.UButton
import app.unchuko.design.components.UButtonStyle
import app.unchuko.ui.AppIconTile
import app.unchuko.ui.FeatureTile
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

/**
 * Runtime permissions asked for on "Get Started" (Ruling R29): notifications on API 33+, legacy storage
 * on API 26–28 (publishing to Movies/Music before scoped storage).
 */
fun onboardingPermissions(sdk: Int = Build.VERSION.SDK_INT): Array<String> = buildList {
    if (sdk >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
    if (sdk <= 28) add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
}.toTypedArray()

/** Figma "01 Welcome". Shown until onboarded; denying a permission still finishes onboarding. */
@Composable
fun WelcomeScreen() {
    val store = koinInject<SettingsStore>()
    val scope = rememberCoroutineScope()
    val finish: () -> Unit = { scope.launch { store.updateDownloads { it.copy(onboarded = true) } } }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { finish() }

    WelcomeContent(onGetStarted = {
        val permissions = onboardingPermissions()
        if (permissions.isEmpty()) finish() else launcher.launch(permissions)
    })
}

@Composable
fun WelcomeContent(onGetStarted: () -> Unit) {
    val colors = UnchukoTheme.colors
    val type = UnchukoTheme.type
    Column(
        Modifier
            .fillMaxSize()
            .background(colors.bg)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 24.dp),
    ) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(56.dp))
            AppIconTile(112.dp, elevated = true)
            Spacer(Modifier.height(28.dp))
            Text("Welcome to Unchuko", style = type.title1, color = colors.label, textAlign = TextAlign.Center)
            Spacer(Modifier.height(8.dp))
            Text(
                "Save videos and music from any app — in exactly the quality you want.",
                style = type.callout,
                color = colors.label2,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(36.dp))
            Column(verticalArrangement = Arrangement.spacedBy(24.dp)) {
                FeatureRow(UIcons.Link, Color(0xFF0A84FF), "Share from any app",
                    "YouTube, Instagram, Facebook, X and 1,000+ sites.")
                FeatureRow(UIcons.Sparkles, Color(0xFFFF9500), "Every quality",
                    "144p to 4K HDR, MP3 to Opus — pick one or many.")
                FeatureRow(UIcons.Shield, Color(0xFF34C759), "Private by design",
                    "No accounts, ads or tracking. Everything stays on your device.")
            }
            Spacer(Modifier.height(24.dp))
        }
        UButton("Get Started", onClick = onGetStarted, style = UButtonStyle.Primary, modifier = Modifier.fillMaxWidth())
        Text(
            "Open source · GPL-3.0 · No sign-up",
            style = type.footnote,
            color = colors.label2,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 8.dp),
        )
    }
}

@Composable
private fun FeatureRow(icon: ImageVector, color: Color, title: String, body: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        FeatureTile(icon, color)
        Column(Modifier.weight(1f)) {
            Text(title, style = UnchukoTheme.type.headline, color = UnchukoTheme.colors.label)
            Text(body, style = UnchukoTheme.type.subhead, color = UnchukoTheme.colors.label2)
        }
    }
}
