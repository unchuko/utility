package app.unchuko.design

import androidx.compose.ui.graphics.Color

enum class ThemeMode { System, Light, Dark, PureBlack }

enum class ResolvedMode { Light, Dark, PureBlack }

enum class AccentPreset(val light: Long, val dark: Long) {
    Iris(0xFF5856D6, 0xFF7D7AFF),
    Blue(0xFF007AFF, 0xFF0A84FF),
    Teal(0xFF30B0C7, 0xFF40C8E0),
    Green(0xFF34C759, 0xFF30D158),
    Orange(0xFFFF9500, 0xFFFF9F0A),
    Pink(0xFFFF2D55, 0xFFFF375F),
    Purple(0xFFAF52DE, 0xFFBF5AF2),
    Graphite(0xFF8E8E93, 0xFF98989D)
}

sealed interface Accent {
    data class Preset(val p: AccentPreset) : Accent
    data class Custom(val argb: Long) : Accent
}

data class UnchukoColors(
    val bg: Color,
    val surface: Color,
    val surface2: Color,
    val fill: Color,
    val label: Color,
    val label2: Color,
    val label3: Color,
    val separator: Color,
    val accent: Color,
    val accentSoft: Color,
    val onAccent: Color,
    val success: Color,
    val warning: Color,
    val danger: Color,
    val glass: Color
)

/**
 * Creates an UnchukoColors scheme for the given mode and accent.
 *
 * Rules:
 * - Preset accents use their table values.
 * - Custom accents go through adjustAccentFor(surface, …).
 * - onAccent is FFFFFF if its contrast with the accent is ≥ 4.5, otherwise 0B0B0F.
 * - accentSoft is the accent at 12% alpha over surface (Light) or 22% over bg (Dark/Black), flattened to opaque.
 * - High contrast: label2 = 3C3C43 (Light) / EBEBF5 (Dark/Black); separator = C6C6C8 / 545458.
 */
fun unchukoColors(mode: ResolvedMode, accent: Accent, highContrast: Boolean): UnchukoColors {
    return when (mode) {
        ResolvedMode.Light -> lightColors(accent, highContrast)
        ResolvedMode.Dark -> darkColors(accent, highContrast)
        ResolvedMode.PureBlack -> pureBlackColors(accent, highContrast)
    }
}

private fun lightColors(accent: Accent, highContrast: Boolean): UnchukoColors {
    val bg = Color(0xFFF2F2F7)
    val surface = Color(0xFFFFFFFF)
    val surface2 = Color(0xFFF7F7FA)
    val fill = Color(0xFFE9E9EF)
    val label = Color(0xFF0B0B0F)
    val label2 = if (highContrast) Color(0xFF3C3C43) else Color(0xFF6E6E76)
    val label3 = Color(0xFFAEAEB2)
    val separator = if (highContrast) Color(0xFFC6C6C8) else Color(0xFFE2E2E7)

    val baseAccentColor = when (accent) {
        is Accent.Preset -> Color(accent.p.light)
        is Accent.Custom -> {
            // Extract RGBA from Long format: 0x0000FF00AARRGGBB
            // Alpha is in bits 31-24 (we ignore bits 39-32 which are also alpha)
            val a = ((accent.argb shr 24) and 0xFF).toInt() / 255f
            val r = ((accent.argb shr 16) and 0xFF).toInt() / 255f
            val g = ((accent.argb shr 8) and 0xFF).toInt() / 255f
            val b = (accent.argb and 0xFF).toInt() / 255f
            Color(r, g, b, a)
        }
    }

    // Adjust all accents for contrast (function returns unchanged if already accessible)
    val accentColor = adjustAccentFor(surface, baseAccentColor, 3.0)

    // Choose onAccent: prefer white if it meets 4.5, otherwise use dark
    val onAccentWhite = Color(0xFFFFFFFF)
    val onAccentDark = Color(0xFF0B0B0F)

    // Per brief: "onAccent is FFFFFF if its contrast with the accent is ≥ 4.5, otherwise 0B0B0F"
    val onAccent = if (contrastRatio(onAccentWhite, accentColor) >= 4.5) {
        onAccentWhite
    } else {
        onAccentDark
    }

    val accentSoft = flattenAlpha(accentColor, surface, 0.12f)

    return UnchukoColors(
        bg = bg,
        surface = surface,
        surface2 = surface2,
        fill = fill,
        label = label,
        label2 = label2,
        label3 = label3,
        separator = separator,
        accent = accentColor,
        accentSoft = accentSoft,
        onAccent = onAccent,
        success = Color(0xFF34C759),
        warning = Color(0xFFFF9F0A),
        danger = Color(0xFFFF3B30),
        glass = Color(0xFFFFFFFF)
    )
}

private fun darkColors(accent: Accent, highContrast: Boolean): UnchukoColors {
    val bg = Color(0xFF000000)
    val surface = Color(0xFF1C1C1E)
    val surface2 = Color(0xFF2C2C2E)
    val fill = Color(0xFF2C2C2E)
    val label = Color(0xFFFFFFFF)
    val label2 = if (highContrast) Color(0xFFEBEBF5) else Color(0xFF98989F)
    val label3 = Color(0xFF5A5A5F)
    val separator = if (highContrast) Color(0xFF545458) else Color(0xFF38383A)

    val baseAccentColor = when (accent) {
        is Accent.Preset -> Color(accent.p.dark)
        is Accent.Custom -> {
            val a = ((accent.argb shr 24) and 0xFF).toInt() / 255f
            val r = ((accent.argb shr 16) and 0xFF).toInt() / 255f
            val g = ((accent.argb shr 8) and 0xFF).toInt() / 255f
            val b = (accent.argb and 0xFF).toInt() / 255f
            Color(r, g, b, a)
        }
    }

    val accentColor = adjustAccentFor(surface, baseAccentColor, 3.0)

    val onAccentWhite = Color(0xFFFFFFFF)
    val onAccentDark = Color(0xFF0B0B0F)
    val onAccent = if (contrastRatio(onAccentWhite, accentColor) >= 4.5) {
        onAccentWhite
    } else {
        onAccentDark
    }

    val accentSoft = flattenAlpha(accentColor, bg, 0.22f)

    return UnchukoColors(
        bg = bg,
        surface = surface,
        surface2 = surface2,
        fill = fill,
        label = label,
        label2 = label2,
        label3 = label3,
        separator = separator,
        accent = accentColor,
        accentSoft = accentSoft,
        onAccent = onAccent,
        success = Color(0xFF30D158),
        warning = Color(0xFFFFD60A),
        danger = Color(0xFFFF453A),
        glass = Color(0xFF1C1C1E)
    )
}

private fun pureBlackColors(accent: Accent, highContrast: Boolean): UnchukoColors {
    val bg = Color(0xFF000000)
    val surface = Color(0xFF0D0D0F)
    val surface2 = Color(0xFF161618)
    val fill = Color(0xFF1C1C1E)
    val label = Color(0xFFFFFFFF)
    val label2 = if (highContrast) Color(0xFFEBEBF5) else Color(0xFF8E8E93)
    val label3 = Color(0xFF48484A)
    val separator = if (highContrast) Color(0xFF545458) else Color(0xFF232326)

    val baseAccentColor = when (accent) {
        is Accent.Preset -> Color(accent.p.dark)
        is Accent.Custom -> {
            val a = ((accent.argb shr 24) and 0xFF).toInt() / 255f
            val r = ((accent.argb shr 16) and 0xFF).toInt() / 255f
            val g = ((accent.argb shr 8) and 0xFF).toInt() / 255f
            val b = (accent.argb and 0xFF).toInt() / 255f
            Color(r, g, b, a)
        }
    }

    val accentColor = adjustAccentFor(surface, baseAccentColor, 3.0)

    val onAccentWhite = Color(0xFFFFFFFF)
    val onAccentDark = Color(0xFF0B0B0F)
    val onAccent = if (contrastRatio(onAccentWhite, accentColor) >= 4.5) {
        onAccentWhite
    } else {
        onAccentDark
    }

    val accentSoft = flattenAlpha(accentColor, bg, 0.22f)

    return UnchukoColors(
        bg = bg,
        surface = surface,
        surface2 = surface2,
        fill = fill,
        label = label,
        label2 = label2,
        label3 = label3,
        separator = separator,
        accent = accentColor,
        accentSoft = accentSoft,
        onAccent = onAccent,
        success = Color(0xFF30D158),
        warning = Color(0xFFFFD60A),
        danger = Color(0xFFFF453A),
        glass = Color(0xFF0D0D0F)
    )
}

/**
 * Flattens an alpha-blended color to an opaque color.
 * Returns the result of compositing [foreground] at [alpha] over [background].
 */
private fun flattenAlpha(foreground: Color, background: Color, alpha: Float): Color {
    val r = foreground.red * alpha + background.red * (1f - alpha)
    val g = foreground.green * alpha + background.green * (1f - alpha)
    val b = foreground.blue * alpha + background.blue * (1f - alpha)
    return Color(r, g, b, 1f)
}
