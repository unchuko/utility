package app.unchuko.design

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Calculates the WCAG 2.x contrast ratio between two colors.
 * Returns a value from 1.0 (no contrast) to 21.0 (maximum contrast).
 */
fun contrastRatio(a: Color, b: Color): Double {
    val lumA = relativeLuminance(a)
    val lumB = relativeLuminance(b)
    val lighter = max(lumA, lumB)
    val darker = min(lumA, lumB)
    return (lighter + 0.05) / (darker + 0.05)
}

/**
 * Adjusts the accent color's lightness to meet the minimum contrast ratio against the background
 * and ensure readable text (white or dark with >= 4.5 contrast).
 *
 * Steps HSL lightness by 4% in one monotonic direction: darker when background luminance > 0.5,
 * lighter otherwise. Stops at the first color where BOTH conditions hold:
 * 1. contrastRatio(color, background) >= min
 * 2. max(contrastRatio(white, color), contrastRatio(dark, color)) >= 4.5
 *
 * Boundaries (L=0 or L=1) always satisfy both conditions.
 */
fun adjustAccentFor(background: Color, accent: Color, min: Double = 3.0): Color {
    val white = Color(1f, 1f, 1f, 1f)
    val dark = Color(0x0B / 255f, 0x0B / 255f, 0x0F / 255f, 1f)
    val isDarkBackground = relativeLuminance(background) <= 0.5

    // Check if original color already meets both requirements
    val whiteContrast = contrastRatio(white, accent)
    val darkContrast = contrastRatio(dark, accent)
    if (contrastRatio(accent, background) >= min && maxOf(whiteContrast, darkContrast) >= 4.5) {
        return accent
    }

    val hsl = rgbToHsl(accent)
    val step = 0.04f
    val direction = if (isDarkBackground) 1 else -1

    var testLightness = hsl[2]
    while (testLightness in 0f..1f) {
        val adjustedHsl = floatArrayOf(hsl[0], hsl[1], testLightness)
        val testColor = hslToRgb(adjustedHsl)

        val bgContrast = contrastRatio(testColor, background)
        val testWhiteContrast = contrastRatio(white, testColor)
        val testDarkContrast = contrastRatio(dark, testColor)

        if (bgContrast >= min && maxOf(testWhiteContrast, testDarkContrast) >= 4.5) {
            return testColor
        }

        testLightness = (testLightness + direction * step).coerceIn(0f, 1f)

        // Bounds always satisfy both conditions
        if (testLightness == 0f || testLightness == 1f) {
            val finalHsl = floatArrayOf(hsl[0], hsl[1], testLightness)
            return hslToRgb(finalHsl)
        }
    }

    // Fallback (should not reach here)
    return accent
}

/**
 * Calculates the relative luminance of a color using the WCAG 2.x formula.
 */
private fun relativeLuminance(color: Color): Double {
    val r = linearize(color.red.toDouble())
    val g = linearize(color.green.toDouble())
    val b = linearize(color.blue.toDouble())
    return 0.2126 * r + 0.7152 * g + 0.0722 * b
}

/**
 * Linearizes an sRGB component for luminance calculation.
 */
private fun linearize(component: Double): Double {
    return if (component <= 0.03928) {
        component / 12.92
    } else {
        ((component + 0.055) / 1.055).pow(2.4)
    }
}

/**
 * Converts an RGB color to HSL.
 * Returns [H, S, L] where H is in [0, 360), S and L are in [0, 1].
 */
private fun rgbToHsl(color: Color): FloatArray {
    val r = color.red
    val g = color.green
    val b = color.blue

    val max = maxOf(r, g, b)
    val min = minOf(r, g, b)
    val delta = max - min

    val l = (max + min) / 2f

    val s = if (delta == 0f) {
        0f
    } else {
        delta / (1f - kotlin.math.abs(2f * l - 1f))
    }

    val h = when {
        delta == 0f -> 0f
        max == r -> 60f * (((g - b) / delta) % 6f)
        max == g -> 60f * (((b - r) / delta) + 2f)
        else -> 60f * (((r - g) / delta) + 4f)
    }

    return floatArrayOf(if (h < 0f) h + 360f else h, s, l)
}

/**
 * Converts HSL to RGB color.
 * Input: [H, S, L] where H is in [0, 360), S and L are in [0, 1].
 */
private fun hslToRgb(hsl: FloatArray): Color {
    val h = hsl[0]
    val s = hsl[1]
    val l = hsl[2]

    val c = (1f - kotlin.math.abs(2f * l - 1f)) * s
    val x = c * (1f - kotlin.math.abs(((h / 60f) % 2f) - 1f))
    val m = l - c / 2f

    val (r1, g1, b1) = when {
        h < 60f -> Triple(c, x, 0f)
        h < 120f -> Triple(x, c, 0f)
        h < 180f -> Triple(0f, c, x)
        h < 240f -> Triple(0f, x, c)
        h < 300f -> Triple(x, 0f, c)
        else -> Triple(c, 0f, x)
    }

    return Color(r1 + m, g1 + m, b1 + m, 1f)
}
