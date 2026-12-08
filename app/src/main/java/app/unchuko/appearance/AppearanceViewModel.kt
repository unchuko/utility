package app.unchuko.appearance

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.unchuko.R
import app.unchuko.data.settings.ThemeSettings
import app.unchuko.design.Accent
import app.unchuko.design.AccentPreset
import app.unchuko.design.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Launcher icons; each is an `<activity-alias>` of MainActivity, exactly one enabled. */
enum class AppIcon(val key: String, val label: String, val alias: String) {
    Light("light", "Light", "app.unchuko.LauncherDefault"),
    Mono("mono", "Mono", "app.unchuko.LauncherMono"),
    Sunset("sunset", "Sunset", "app.unchuko.LauncherSunset");

    companion object {
        // Unknown keys, including the removed "default" icon, fall back to Light (the manifest-enabled launcher).
        fun fromKey(key: String?): AppIcon = entries.firstOrNull { it.key == key } ?: Light
    }
}

/** Splash theme showing this icon (values-v31/themes.xml); MainActivity passes it to setSplashScreenTheme. */
val AppIcon.splashTheme: Int
    get() = when (this) {
        AppIcon.Light -> R.style.Theme_Unchuko_Starting
        AppIcon.Mono -> R.style.Theme_Unchuko_Starting_Mono
        AppIcon.Sunset -> R.style.Theme_Unchuko_Starting_Sunset
    }

fun interface AppIconSwitcher {
    fun apply(icon: AppIcon)
}

/** Old launcher aliases no AppIcon uses any more; still in the manifest (see the note there), always switched off. */
val LEGACY_LAUNCHER_ALIASES = listOf("app.unchuko.LauncherLight")

/**
 * Enables [AppIcon.alias] first (so a launcher entry always exists), then disables the others and the legacy ones.
 * API 33+: one setComponentEnabledSettings call (one PACKAGE_CHANGED broadcast), the target still first.
 */
class PackageManagerIconSwitcher(private val context: Context) : AppIconSwitcher {
    override fun apply(icon: AppIcon) {
        val pm = context.packageManager
        val states = listOf(icon.alias to PackageManager.COMPONENT_ENABLED_STATE_ENABLED) +
            (AppIcon.entries.filter { it != icon }.map { it.alias } + LEGACY_LAUNCHER_ALIASES)
                .map { it to PackageManager.COMPONENT_ENABLED_STATE_DISABLED }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.setComponentEnabledSettings(
                states.map { (alias, state) ->
                    PackageManager.ComponentEnabledSetting(
                        ComponentName(context.packageName, alias), state, PackageManager.DONT_KILL_APP,
                    )
                },
            )
        } else {
            states.forEach { (alias, state) ->
                pm.setComponentEnabledSetting(ComponentName(context.packageName, alias), state, PackageManager.DONT_KILL_APP)
            }
        }
    }
}

const val ICON_NOTICE_MESSAGE = "Your new icon will appear on your home screen after you leave the app."

const val INVALID_HEX_MESSAGE = "Enter a color like #FF6B5B"

private val HEX = Regex("#[0-9A-Fa-f]{6}")

/** "#RRGGBB" (case-insensitive) → opaque ARGB, else null. */
fun parseHex(text: String): Long? =
    if (HEX.matches(text)) 0xFF000000L or text.substring(1).toLong(16) else null

/** Fully saturated, full-value colour for [hue] (0–360°) as "#RRGGBB". */
fun hueToHex(hue: Float): String {
    val h = ((hue % 360f) + 360f) % 360f / 60f
    val x = 1f - kotlin.math.abs(h % 2f - 1f)
    val (r, g, b) = when (h.toInt()) {
        0 -> Triple(1f, x, 0f)
        1 -> Triple(x, 1f, 0f)
        2 -> Triple(0f, 1f, x)
        3 -> Triple(0f, x, 1f)
        4 -> Triple(x, 0f, 1f)
        else -> Triple(1f, 0f, x)
    }
    fun c(v: Float) = Math.round(v * 255f).coerceIn(0, 255)
    return "#%02X%02X%02X".format(c(r), c(g), c(b))
}

/** Hue (0–360°) of an ARGB colour, for placing the slider on an existing custom accent. */
fun hueOf(argb: Long): Float {
    val r = ((argb shr 16) and 0xFF) / 255f
    val g = ((argb shr 8) and 0xFF) / 255f
    val b = (argb and 0xFF) / 255f
    val max = maxOf(r, g, b)
    val d = max - minOf(r, g, b)
    if (d == 0f) return 0f
    val h = when (max) {
        r -> ((g - b) / d).mod(6f)
        g -> (b - r) / d + 2f
        else -> (r - g) / d + 4f
    }
    return h * 60f
}

fun hexOf(argb: Long): String = "#%06X".format(argb and 0xFFFFFF)

/** Display name of the accent ("Iris", "Custom"). */
fun Accent.displayName(): String = when (this) {
    is Accent.Preset -> p.name
    is Accent.Custom -> "Custom"
}

/** Appearance screen: every change is written straight to SettingsStore.theme, which the theme reads (live). */
class AppearanceViewModel(
    theme: Flow<ThemeSettings>,
    private val update: suspend ((ThemeSettings) -> ThemeSettings) -> Unit,
    private val enabledIcon: () -> AppIcon? = { null },
) : ViewModel() {
    val state: StateFlow<ThemeSettings> = theme.stateIn(viewModelScope, SharingStarted.Eagerly, ThemeSettings())

    private val _hexError = MutableStateFlow<String?>(null)
    val hexError: StateFlow<String?> = _hexError.asStateFlow()

    private val _iconNotice = MutableStateFlow<String?>(null)
    /** [ICON_NOTICE_MESSAGE] after a new icon is picked, until [dismissIconNotice]. */
    val iconNotice: StateFlow<String?> = _iconNotice.asStateFlow()

    private fun edit(transform: (ThemeSettings) -> ThemeSettings) {
        viewModelScope.launch { update(transform) }
    }

    fun selectMode(mode: ThemeMode) = edit { it.copy(mode = mode) }

    fun selectPreset(preset: AccentPreset) = edit { it.copy(accent = Accent.Preset(preset)) }

    /** Saves a "#RRGGBB" custom accent; anything else sets [hexError] and saves nothing. */
    fun applyCustomHex(text: String): Boolean {
        val argb = parseHex(text.trim())
        if (argb == null) {
            _hexError.value = INVALID_HEX_MESSAGE
            return false
        }
        _hexError.value = null
        edit { it.copy(accent = Accent.Custom(argb)) }
        return true
    }

    fun clearHexError() {
        _hexError.value = null
    }

    fun setTintFromArtwork(on: Boolean) = edit { it.copy(tintFromArtwork = on) }

    fun setHighContrast(on: Boolean) = edit { it.copy(highContrast = on) }

    /**
     * Only saves the icon: IconApplier switches the launcher alias after the app is left (switching in the
     * foreground makes some launchers close the app). Re-picking the current icon does nothing.
     */
    fun selectIcon(icon: AppIcon) {
        if (AppIcon.fromKey(state.value.appIcon) == icon) return
        edit { it.copy(appIcon = icon.key) }
        // Picking back the icon the launcher still shows changes nothing on the home screen.
        _iconNotice.value = if (enabledIcon() == icon) null else ICON_NOTICE_MESSAGE
    }

    fun dismissIconNotice() {
        _iconNotice.value = null
    }

    /**
     * Onboarding "Skip": back to the default theme mode, accent and icon (Light, so no launcher switch happens at
     * the next stop). Settings the onboarding screen doesn't offer (high contrast, tint) are left alone.
     */
    fun restoreOnboardingDefaults() {
        val defaults = ThemeSettings()
        edit { it.copy(mode = defaults.mode, accent = defaults.accent, appIcon = defaults.appIcon) }
        _iconNotice.value = null
    }
}
