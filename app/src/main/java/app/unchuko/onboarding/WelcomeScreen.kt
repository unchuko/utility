package app.unchuko.onboarding

import android.Manifest
import android.os.Build
import androidx.compose.animation.core.Animatable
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.unchuko.data.settings.DownloadSettings
import app.unchuko.design.UIcons
import app.unchuko.design.UnchukoTheme
import app.unchuko.design.components.UButton
import app.unchuko.design.components.UButtonStyle
import app.unchuko.design.motion.UMotion
import app.unchuko.design.motion.orSnap
import app.unchuko.ui.AppIconTile
import app.unchuko.ui.FeatureTile
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/**
 * Runtime permissions asked for after the spotlight tips (finished or skipped): notifications on API 33+, legacy
 * storage on API 26–28 (publishing to Movies/Music before scoped storage). Denial is fine.
 */
fun onboardingPermissions(sdk: Int = Build.VERSION.SDK_INT): Array<String> = buildList {
    if (sdk >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
    if (sdk <= 28) add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
}.toTypedArray()

/** First-run screens before the shell; the tips run inside the shell. */
/** [MakeItYoursUpdate]: Make it yours offered once to a user who onboarded before it existed (no Welcome). */
enum class OnboardingStage { Welcome, MakeItYours, MakeItYoursUpdate, Shell }

/**
 * Not onboarded → the saved step (unknown values fall back to Welcome, never a blank screen). Onboarded but Make
 * it yours never offered → [OnboardingStage.MakeItYoursUpdate], except on a share/deep-link launch
 * ([launchedByLink]), which goes straight to the shell and leaves it for the next normal launch.
 */
fun onboardingStage(s: DownloadSettings, launchedByLink: Boolean = false): OnboardingStage = when {
    s.onboarded && (s.appearanceOffered || launchedByLink) -> OnboardingStage.Shell
    s.onboarded -> OnboardingStage.MakeItYoursUpdate
    s.onboardingStep == DownloadSettings.STEP_APPEARANCE -> OnboardingStage.MakeItYours
    else -> OnboardingStage.Welcome
}

private const val ICON_MILLIS = 300
private const val ITEMS_DELAY_MILLIS = 300
private const val ITEM_STAGGER_MILLIS = 60
private const val ITEM_COUNT = 6 // title, subtitle, three feature rows, Get Started
private val ITEM_RISE = 16.dp

/**
 * Figma "01 Welcome". Entrance (< 1 s): the icon scales 0.8 → 1 and fades in, then title, subtitle, the three rows
 * and Get Started rise 16 dp and fade in, 60 ms apart. Static on frame 1 with "Remove animations", and it plays
 * once (not again after rotation).
 */
@Composable
fun WelcomeContent(onGetStarted: () -> Unit) {
    val colors = UnchukoTheme.colors
    val type = UnchukoTheme.type
    val reduced = UnchukoTheme.reducedMotion
    var played by rememberSaveable { mutableStateOf(false) }
    val start = if (reduced || played) 1f else 0f
    val icon = remember { Animatable(start) }
    val items = remember { List(ITEM_COUNT) { Animatable(start) } }
    LaunchedEffect(reduced) {
        coroutineScope {
            launch { icon.animateTo(1f, UMotion.enterTween<Float>(ICON_MILLIS).orSnap(reduced)) }
            items.forEachIndexed { i, a ->
                launch {
                    a.animateTo(
                        1f,
                        UMotion.enterTween<Float>(UMotion.MediumMillis, ITEMS_DELAY_MILLIS + i * ITEM_STAGGER_MILLIS)
                            .orSnap(reduced),
                    )
                }
            }
        }
        played = true
    }
    val risePx = with(LocalDensity.current) { ITEM_RISE.toPx() }
    fun Modifier.item(i: Int) = graphicsLayer {
        val p = items[i].value
        alpha = p
        translationY = (1f - p) * risePx
    }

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
            AppIconTile(
                112.dp,
                elevated = true,
                modifier = Modifier.graphicsLayer {
                    val p = icon.value
                    alpha = p
                    val s = 0.8f + 0.2f * p
                    scaleX = s
                    scaleY = s
                },
            )
            Spacer(Modifier.height(28.dp))
            Text("Welcome to Unchuko", style = type.title1, color = colors.label, textAlign = TextAlign.Center,
                modifier = Modifier.item(0))
            Spacer(Modifier.height(8.dp))
            Text(
                "Save videos and music from any app — in exactly the quality you want.",
                style = type.callout,
                color = colors.label2,
                textAlign = TextAlign.Center,
                modifier = Modifier.item(1),
            )
            Spacer(Modifier.height(36.dp))
            Column(verticalArrangement = Arrangement.spacedBy(24.dp)) {
                FeatureRow(UIcons.Link, Color(0xFF0A84FF), "Share from any app",
                    "YouTube, Instagram, Facebook, X and 1,000+ sites.", Modifier.item(2))
                FeatureRow(UIcons.Sparkles, Color(0xFFFF9500), "Every quality",
                    "144p to 4K HDR, MP3 to Opus — pick one or many.", Modifier.item(3))
                FeatureRow(UIcons.Shield, Color(0xFF34C759), "Private by design",
                    "No accounts, ads or tracking. Everything stays on your device.", Modifier.item(4))
            }
            Spacer(Modifier.height(24.dp))
        }
        Column(Modifier.item(5)) {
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
}

@Composable
private fun FeatureRow(icon: ImageVector, color: Color, title: String, body: String, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        FeatureTile(icon, color)
        Column(Modifier.weight(1f)) {
            Text(title, style = UnchukoTheme.type.headline, color = UnchukoTheme.colors.label)
            Text(body, style = UnchukoTheme.type.subhead, color = UnchukoTheme.colors.label2)
        }
    }
}
