package app.unchuko.appearance

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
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
    Default("default", "Default", "app.unchuko.LauncherDefault"),
    Mono("mono", "Mono", "app.unchuko.LauncherMono"),
    Light("light", "Light", "app.unchuko.LauncherLight"),
    Sunset("sunset", "Sunset", "app.unchuko.LauncherSunset");

    companion object {
        fun fromKey(key: String?): AppIcon = entries.firstOrNull { it.key == key } ?: Default
    }
}

fun interface AppIconSwitcher {
    fun apply(icon: AppIcon)
}

/** Enables [AppIcon.alias] first (so a launcher entry always exists), then disables the others. */
class PackageManagerIconSwitcher(private val context: Context) : AppIconSwitcher {
    override fun apply(icon: AppIcon) {
        val pm = context.packageManager
        fun set(alias: String, state: Int) = pm.setComponentEnabledSetting(
            ComponentName(context.packageName, alias), state, PackageManager.DONT_KILL_APP,
        )
        set(icon.alias, PackageManager.COMPONENT_ENABLED_STATE_ENABLED)
        AppIcon.entries.filter { it != icon }.forEach { set(it.alias, PackageManager.COMPONENT_ENABLED_STATE_DISABLED) }
    }
}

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
    private val icons: AppIconSwitcher,
) : ViewModel() {
    val state: StateFlow<ThemeSettings> = theme.stateIn(viewModelScope, SharingStarted.Eagerly, ThemeSettings())

    private val _hexError = MutableStateFlow<String?>(null)
    val hexError: StateFlow<String?> = _hexError.asStateFlow()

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

    fun selectIcon(icon: AppIcon) {
        icons.apply(icon)
        edit { it.copy(appIcon = icon.key) }
    }
}
