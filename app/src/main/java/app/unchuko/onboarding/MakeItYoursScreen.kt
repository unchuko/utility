package app.unchuko.onboarding

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.unchuko.appearance.AccentSwatches
import app.unchuko.appearance.AppIcon
import app.unchuko.appearance.AppearanceViewModel
import app.unchuko.appearance.CustomAccentSheet
import app.unchuko.appearance.IconNotice
import app.unchuko.appearance.MODE_LABELS
import app.unchuko.appearance.ThemeTile
import app.unchuko.appearance.displayName
import app.unchuko.data.settings.ThemeSettings
import app.unchuko.design.ResolvedMode
import app.unchuko.design.ThemeMode
import app.unchuko.design.UnchukoTheme
import app.unchuko.design.components.UButton
import app.unchuko.design.components.UButtonStyle
import app.unchuko.design.components.UGroup
import app.unchuko.design.unchukoColors
import app.unchuko.ui.AppIconTile
import org.koin.androidx.compose.koinViewModel

const val MAKE_IT_YOURS_PREVIEW = "makeItYours.preview"

fun iconTileTag(icon: AppIcon) = "makeItYours.icon.${icon.key}"

/** TalkBack summary of the live preview, e.g. "Preview: Dark theme, Iris accent, Mono icon". */
fun previewDescription(theme: ThemeSettings): String {
    val mode = MODE_LABELS.first { it.first == theme.mode }.second
    return "Preview: $mode theme, ${theme.accent.displayName()} accent, ${AppIcon.fromKey(theme.appIcon).label} icon"
}

/**
 * Onboarding step 2: theme, accent and app icon with a live preview, opening on the current settings. Every tap is
 * saved at once (as in Appearance; the launcher icon itself switches after the app is left). Continue keeps the
 * picks; Skip restores the defaults (system theme, default accent, Light icon), or with [keepCurrentOnSkip] (a user
 * who updated) writes nothing. Both finish ([onDone]). Back calls [onBack].
 */
@Composable
fun MakeItYoursScreen(
    onDone: () -> Unit,
    onBack: () -> Unit,
    vm: AppearanceViewModel = koinViewModel(),
    keepCurrentOnSkip: Boolean = false,
) {
    val theme by vm.state.collectAsStateWithLifecycle()
    val iconNotice by vm.iconNotice.collectAsStateWithLifecycle()
    var customPicker by rememberSaveable { mutableStateOf(false) }
    val colors = UnchukoTheme.colors
    BackHandler(onBack = onBack)

    Column(
        Modifier
            .fillMaxSize()
            .background(colors.bg)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 16.dp),
    ) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Spacer(Modifier.height(24.dp))
            Text("Make it yours", style = UnchukoTheme.type.title1, color = colors.label,
                textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            Text("Pick a look. You can change it any time in Settings.", style = UnchukoTheme.type.callout,
                color = colors.label2, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            MakeItYoursPreview(theme)
            UGroup(label = "THEME") {
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 16.dp, horizontal = 8.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) {
                    MODE_LABELS.forEach { (mode, label) ->
                        ThemeTile(mode, label, theme, selected = theme.mode == mode) { vm.selectMode(mode) }
                    }
                }
            }
            UGroup(label = "ACCENT COLOR") {
                AccentSwatches(theme.accent, onPreset = vm::selectPreset, onCustom = { customPicker = true })
            }
            UGroup(label = "APP ICON") {
                IconChoices(AppIcon.fromKey(theme.appIcon), onSelect = vm::selectIcon)
                iconNotice?.let { IconNotice(it, onDismiss = vm::dismissIconNotice) }
            }
            Spacer(Modifier.height(8.dp))
        }
        UButton("Continue", onClick = onDone, style = UButtonStyle.Primary,
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
        UButton("Skip", onClick = {
            if (!keepCurrentOnSkip) vm.restoreOnboardingDefaults()
            onDone()
        }, style = UButtonStyle.Plain,
            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp))
    }

    if (customPicker) CustomAccentSheet(vm, theme.accent, onDismiss = { customPicker = false })
}

@Composable
private fun IconChoices(current: AppIcon, onSelect: (AppIcon) -> Unit) {
    val colors = UnchukoTheme.colors
    Row(
        Modifier.fillMaxWidth().padding(vertical = 16.dp, horizontal = 8.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
    ) {
        AppIcon.entries.forEach { icon ->
            val selected = icon == current
            val shape = RoundedCornerShape(16.dp)
            Column(
                Modifier
                    .testTag(iconTileTag(icon))
                    .clip(shape)
                    .clickable(role = Role.RadioButton) { onSelect(icon) }
                    .semantics { this.selected = selected }
                    .padding(6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AppIconTile(
                    56.dp,
                    icon = icon,
                    modifier = if (selected) Modifier.border(2.5.dp, colors.accent, RoundedCornerShape(16.dp)) else Modifier,
                )
                Text(icon.label, style = UnchukoTheme.type.footnote, color = if (selected) colors.accent else colors.label)
            }
        }
    }
}

/** The chosen icon plus accent-tinted sample text and button, drawn in the chosen theme. */
@Composable
private fun MakeItYoursPreview(theme: ThemeSettings) {
    val dark = isSystemInDarkTheme()
    val mode = when (theme.mode) {
        ThemeMode.System -> if (dark) ResolvedMode.Dark else ResolvedMode.Light
        ThemeMode.Light -> ResolvedMode.Light
        ThemeMode.Dark -> ResolvedMode.Dark
        ThemeMode.PureBlack -> ResolvedMode.PureBlack
    }
    val c = unchukoColors(mode, theme.accent, theme.highContrast)
    val shape = RoundedCornerShape(16.dp)
    val description = previewDescription(theme)
    Column(
        Modifier
            .testTag(MAKE_IT_YOURS_PREVIEW)
            .clearAndSetSemantics { contentDescription = description }
            .fillMaxWidth()
            .clip(shape)
            .background(c.bg)
            .border(1.dp, c.separator, shape)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            AppIconTile(56.dp, icon = AppIcon.fromKey(theme.appIcon))
            Column {
                Text("Unchuko", style = UnchukoTheme.type.headline, color = c.label)
                Text("Saved in Library", style = UnchukoTheme.type.footnote, color = c.accent)
            }
        }
        Box(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(c.accent).padding(vertical = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text("Download", style = UnchukoTheme.type.headline, color = c.onAccent)
        }
    }
}
