package app.unchuko.data.settings

import app.unchuko.design.Accent
import app.unchuko.design.AccentPreset
import app.unchuko.design.ThemeMode

data class ThemeSettings(
    val mode: ThemeMode = ThemeMode.System,
    val accent: Accent = Accent.Preset(AccentPreset.Iris),
    val tintFromArtwork: Boolean = true,
    val highContrast: Boolean = false,
    val appIcon: String = "default"
)
