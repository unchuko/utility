package app.unchuko.appearance

import app.unchuko.ui.AppIconTile
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import app.unchuko.data.settings.ThemeSettings
import app.unchuko.design.Accent
import app.unchuko.design.AccentPreset
import app.unchuko.design.ResolvedMode
import app.unchuko.design.ThemeMode
import app.unchuko.design.UIcons
import app.unchuko.design.UnchukoColors
import app.unchuko.design.UnchukoTheme
import app.unchuko.design.components.UButton
import app.unchuko.design.components.UButtonStyle
import app.unchuko.design.components.UGroup
import app.unchuko.design.components.UListRow
import app.unchuko.design.components.USeparator
import app.unchuko.design.components.USheet
import app.unchuko.design.components.UToggle
import app.unchuko.design.unchukoColors
import app.unchuko.settings.SettingsSubScreen
import org.koin.androidx.compose.koinViewModel

internal val MODE_LABELS = listOf(
    ThemeMode.System to "System", ThemeMode.Light to "Light", ThemeMode.Dark to "Dark", ThemeMode.PureBlack to "Pure Black",
)

/** Figma "09 Appearance · Theme". Everything writes to SettingsStore.theme; MainActivity's theme re-renders live. */
@Composable
fun AppearanceScreen(onBack: () -> Unit, vm: AppearanceViewModel = koinViewModel()) {
    val theme by vm.state.collectAsStateWithLifecycle()
    val iconNotice by vm.iconNotice.collectAsStateWithLifecycle()
    var customPicker by remember { mutableStateOf(false) }
    var iconPicker by remember { mutableStateOf(false) }

    SettingsSubScreen("Appearance", onBack, backLabel = "Settings") {
        LivePreview()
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
        UGroup(footer = "Tint from artwork colors the player and detail screens using the thumbnail.") {
            UListRow("Tint from artwork", icon = UIcons.Sparkles, tileColor = Color(0xFFFF9500), trailing = {
                UToggle(checked = theme.tintFromArtwork, onCheckedChange = vm::setTintFromArtwork)
            })
            USeparator()
            UListRow("High contrast", icon = UIcons.Info, tileColor = Color(0xFF8E8E93), trailing = {
                UToggle(checked = theme.highContrast, onCheckedChange = vm::setHighContrast)
            })
            USeparator()
            UListRow("App icon", value = AppIcon.fromKey(theme.appIcon).label, icon = UIcons.Palette,
                tileColor = Color(0xFF5856D6), onClick = { iconPicker = true })
            iconNotice?.let { notice ->
                USeparator()
                IconNotice(notice, onDismiss = vm::dismissIconNotice)
            }
        }
    }

    if (customPicker) CustomAccentSheet(vm, theme.accent, onDismiss = { customPicker = false })
    if (iconPicker) AppIconSheet(AppIcon.fromKey(theme.appIcon), onSelect = {
        iconPicker = false
        vm.selectIcon(it)
    }, onDismiss = { iconPicker = false })
}

/** The icon switch waits until the app is left; announced politely by TalkBack. */
@Composable
internal fun IconNotice(text: String, onDismiss: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(text, style = UnchukoTheme.type.footnote, color = UnchukoTheme.colors.label2, modifier = Modifier.weight(1f))
        UButton("OK", onClick = onDismiss, style = UButtonStyle.Plain)
    }
}

/** Rendered with the current theme, so it always shows the live selection. */
@Composable
private fun LivePreview() {
    val colors = UnchukoTheme.colors
    val shape = RoundedCornerShape(16.dp)
    Column(
        Modifier.fillMaxWidth().shadow(8.dp, shape, ambientColor = Color(0x14000000), spotColor = Color(0x14000000))
            .clip(shape).background(colors.surface).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(
                Modifier.size(88.dp, 50.dp).clip(RoundedCornerShape(8.dp))
                    .background(Brush.linearGradient(listOf(colors.accent, colors.accent.copy(alpha = 0.45f)))),
            )
            Column {
                Text("Live preview", style = UnchukoTheme.type.subheadEmphasized, color = colors.label)
                Text("Changes apply instantly", style = UnchukoTheme.type.footnote, color = colors.label2)
            }
        }
        UButton("Download", onClick = {}, style = UButtonStyle.Primary, modifier = Modifier.fillMaxWidth())
    }
}

private fun previewColors(mode: ResolvedMode, theme: ThemeSettings): UnchukoColors =
    unchukoColors(mode, theme.accent, theme.highContrast)

@Composable
internal fun ThemeTile(mode: ThemeMode, label: String, theme: ThemeSettings, selected: Boolean, onClick: () -> Unit) {
    val colors = UnchukoTheme.colors
    val shape = RoundedCornerShape(12.dp)
    Column(
        Modifier.clickable(onClick = onClick).padding(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            Modifier.size(62.dp, 96.dp)
                .then(
                    if (selected) Modifier.border(2.5.dp, colors.accent, shape)
                    else Modifier.border(1.dp, colors.separator, shape)
                )
                .padding(if (selected) 2.5.dp else 1.dp)
                .clip(RoundedCornerShape(10.dp)),
        ) {
            when (mode) {
                ThemeMode.System -> Row {
                    MiniPhone(previewColors(ResolvedMode.Light, theme), Modifier.weight(1f))
                    MiniPhone(previewColors(ResolvedMode.Dark, theme), Modifier.weight(1f))
                }
                ThemeMode.Light -> MiniPhone(previewColors(ResolvedMode.Light, theme), Modifier.fillMaxWidth())
                ThemeMode.Dark -> MiniPhone(previewColors(ResolvedMode.Dark, theme), Modifier.fillMaxWidth())
                ThemeMode.PureBlack -> MiniPhone(previewColors(ResolvedMode.PureBlack, theme), Modifier.fillMaxWidth())
            }
        }
        Text(label, style = UnchukoTheme.type.footnote, color = if (selected) colors.accent else colors.label)
        Radio(selected)
    }
}

/** A tiny screen: bg, two surface cards and an accent button. */
@Composable
private fun MiniPhone(c: UnchukoColors, modifier: Modifier) {
    Column(
        modifier.fillMaxHeight().background(c.bg).padding(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(Modifier.fillMaxWidth(0.6f).height(5.dp).clip(RoundedCornerShape(2.dp)).background(c.label))
        Box(Modifier.fillMaxWidth().height(22.dp).clip(RoundedCornerShape(4.dp)).background(c.surface))
        Box(Modifier.fillMaxWidth().height(22.dp).clip(RoundedCornerShape(4.dp)).background(c.surface))
        Spacer(Modifier.weight(1f))
        Box(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(3.dp)).background(c.accent))
    }
}

@Composable
private fun Radio(selected: Boolean) {
    val colors = UnchukoTheme.colors
    Box(
        Modifier.size(20.dp).clip(CircleShape)
            .then(if (selected) Modifier.background(colors.accent) else Modifier.border(1.5.dp, colors.label3, CircleShape)),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) Icon(UIcons.Check, contentDescription = "Selected", tint = colors.onAccent, modifier = Modifier.size(12.dp))
    }
}

/** Preset colour as it will render in the current light/dark mode. */
@Composable
private fun presetSwatch(p: AccentPreset): Color {
    val dark = UnchukoTheme.colors.bg == Color(0xFF000000)
    return Color(if (dark) p.dark else p.light)
}

private val RAINBOW = Brush.sweepGradient(
    listOf(Color.Red, Color.Yellow, Color.Green, Color.Cyan, Color.Blue, Color.Magenta, Color.Red),
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AccentSwatches(current: Accent, onPreset: (AccentPreset) -> Unit, onCustom: () -> Unit) {
    FlowRow(
        Modifier.fillMaxWidth().padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        AccentPreset.entries.forEach { p ->
            Swatch(SolidColor(presetSwatch(p)), selected = current == Accent.Preset(p), description = p.name, onClick = { onPreset(p) })
        }
        val custom = current as? Accent.Custom
        Swatch(
            if (custom != null) SolidColor(Color(custom.argb)) else RAINBOW,
            selected = custom != null,
            description = "Custom color",
            onClick = onCustom,
        ) {
            Icon(UIcons.Plus, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
        }
    }
}

/** 32dp swatch; selected = white 3dp inner ring + 2.5dp accent outer ring. */
@Composable
private fun Swatch(
    fill: Brush,
    selected: Boolean,
    description: String,
    size: Dp = 32.dp,
    onClick: () -> Unit,
    content: @Composable () -> Unit = {},
) {
    val ring = UnchukoTheme.colors.accent
    Box(
        Modifier.size(size + 11.dp).clip(CircleShape)
            .then(if (selected) Modifier.border(2.5.dp, ring, CircleShape) else Modifier)
            .clickable(onClickLabel = description, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(size).clip(CircleShape).background(fill)
                .then(if (selected) Modifier.border(3.dp, Color.White, CircleShape) else Modifier),
            contentAlignment = Alignment.Center,
        ) { content() }
    }
}

@Composable
internal fun CustomAccentSheet(vm: AppearanceViewModel, current: Accent, onDismiss: () -> Unit) {
    val colors = UnchukoTheme.colors
    val start = (current as? Accent.Custom)?.argb ?: 0xFFFF6B5BL
    var hue by remember { mutableFloatStateOf(hueOf(start)) }
    var hex by remember { mutableStateOf(hexOf(start)) }
    val error by vm.hexError.collectAsStateWithLifecycle()
    val previewColor = parseHex(hex)?.let { Color(it) } ?: colors.fill

    fun apply() {
        if (vm.applyCustomHex(hex)) onDismiss()
    }

    USheet(onDismiss = {
        vm.clearHexError()
        onDismiss()
    }) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("Custom color", style = UnchukoTheme.type.headline, color = colors.label)
            Box(Modifier.fillMaxWidth().height(12.dp).clip(RoundedCornerShape(6.dp))
                .background(Brush.horizontalGradient((0..6).map { Color(parseHex(hueToHex(it * 60f))!!) })))
            Slider(
                value = hue,
                onValueChange = {
                    hue = it
                    hex = hueToHex(it)
                    vm.clearHexError()
                },
                valueRange = 0f..360f,
                colors = SliderDefaults.colors(thumbColor = previewColor, activeTrackColor = previewColor),
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(36.dp).clip(CircleShape).background(previewColor))
                BasicTextField(
                    value = hex,
                    onValueChange = {
                        hex = it // validated whole on apply; pasted text is never truncated
                        vm.clearHexError()
                    },
                    singleLine = true,
                    textStyle = UnchukoTheme.type.body.copy(color = colors.label),
                    cursorBrush = SolidColor(colors.accent),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { apply() }),
                    modifier = Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).background(colors.fill)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                )
            }
            error?.let { Text(it, style = UnchukoTheme.type.footnote, color = colors.danger) }
            UButton("Use color", onClick = ::apply, style = UButtonStyle.Primary, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.width(1.dp))
        }
    }
}


@Composable
private fun AppIconSheet(current: AppIcon, onSelect: (AppIcon) -> Unit, onDismiss: () -> Unit) {
    USheet(onDismiss = onDismiss) {
        UGroup(label = "App icon", footer = "Your launcher may take a moment to show the new icon.", modifier = Modifier.padding(16.dp)) {
            AppIcon.entries.forEachIndexed { i, icon ->
                if (i > 0) USeparator()
                Row(
                    Modifier.fillMaxWidth().clickable { onSelect(icon) }.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    AppIconTile(40.dp, icon = icon)
                    Text(icon.label, style = UnchukoTheme.type.body, color = UnchukoTheme.colors.label, modifier = Modifier.weight(1f))
                    if (icon == current) {
                        Icon(UIcons.Check, contentDescription = "Selected", tint = UnchukoTheme.colors.accent, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}
