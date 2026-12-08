package app.unchuko.design

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.unchuko.design.motion.LocalReducedMotion
import app.unchuko.design.motion.rememberReducedMotion

/**
 * Spacing tokens on an 8-pt grid.
 */
@Immutable
object Spacing {
    val xs: Dp = 4.dp
    val sm: Dp = 8.dp
    val md: Dp = 12.dp
    val lg: Dp = 16.dp
    val xl: Dp = 20.dp
    val xxl: Dp = 24.dp
    val xxxl: Dp = 32.dp
}

/**
 * Border radius tokens.
 */
@Immutable
object Radius {
    val sm: Dp = 8.dp
    val md: Dp = 12.dp
    val lg: Dp = 16.dp
    val xl: Dp = 22.dp
    val sheet: Dp = 28.dp
    val full: Dp = 999.dp
}

private val LocalUnchukoColors = staticCompositionLocalOf<UnchukoColors> {
    error("No UnchukoColors provided")
}

private val LocalUnchukoType = staticCompositionLocalOf<UnchukoType> {
    UnchukoType.Default
}

private val LocalArtworkTint = staticCompositionLocalOf<List<Color>?> {
    null
}

/**
 * Main theme composable for Unchuko.
 *
 * @param mode Theme mode (System resolves to Light/Dark via isSystemInDarkTheme)
 * @param accent Accent color (preset or custom)
 * @param highContrast Whether to use high contrast colors
 * @param artworkTint Optional artwork tint colors for player screens
 * @param reducedMotion Provided as LocalReducedMotion; defaults to the live "Remove animations" setting
 * @param content Composable content
 */
@Composable
fun UnchukoTheme(
    mode: ThemeMode = ThemeMode.System,
    accent: Accent = Accent.Preset(AccentPreset.Iris),
    highContrast: Boolean = false,
    artworkTint: List<Color>? = null,
    reducedMotion: Boolean = rememberReducedMotion(),
    content: @Composable () -> Unit
) {
    val resolvedMode = when (mode) {
        ThemeMode.System -> if (isSystemInDarkTheme()) ResolvedMode.Dark else ResolvedMode.Light
        ThemeMode.Light -> ResolvedMode.Light
        ThemeMode.Dark -> ResolvedMode.Dark
        ThemeMode.PureBlack -> ResolvedMode.PureBlack
    }

    val colors = unchukoColors(resolvedMode, accent, highContrast)
    val type = UnchukoType.Default

    CompositionLocalProvider(
        LocalUnchukoColors provides colors,
        LocalUnchukoType provides type,
        LocalArtworkTint provides artworkTint,
        LocalReducedMotion provides reducedMotion
    ) {
        content()
    }
}

/**
 * Accessor object for theme values.
 */
object UnchukoTheme {
    /**
     * Current color scheme.
     */
    val colors: UnchukoColors
        @Composable
        get() = LocalUnchukoColors.current

    /**
     * Current typography scale.
     */
    val type: UnchukoType
        @Composable
        get() = LocalUnchukoType.current

    /**
     * Current artwork tint colors (if any).
     */
    val artworkTint: List<Color>?
        @Composable
        get() = LocalArtworkTint.current

    /**
     * True when the system "Remove animations" setting is on: show end states on frame 1.
     */
    val reducedMotion: Boolean
        @Composable
        get() = LocalReducedMotion.current
}
