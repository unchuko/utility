package app.unchuko.player

import android.app.Activity
import android.content.pm.ActivityInfo
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

/**
 * Fullscreen video: [on] locks landscape (either way round) and hides the status/nav bars (a swipe shows them
 * briefly); off releases the orientation and shows the bars again.
 */
fun Activity.setVideoFullscreen(on: Boolean) {
    requestedOrientation = if (on) {
        ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
    } else {
        ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }
    setSystemBarsHidden(on)
}

/** Hides (immersive, swipe to reveal transiently) or shows the system bars without touching the orientation. */
internal fun Activity.setSystemBarsHidden(hidden: Boolean) {
    val insets = WindowCompat.getInsetsController(window, window.decorView)
    if (hidden) {
        insets.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        insets.hide(WindowInsetsCompat.Type.systemBars())
    } else {
        insets.show(WindowInsetsCompat.Type.systemBars())
    }
}

/** 9:16 (Shorts, reels) or square. Unknown size (0×0) counts as wide until the player reports it. */
internal fun isVerticalVideo(width: Int, height: Int): Boolean = width > 0 && height > 0 && height >= width

/**
 * Orientation the video screen asks for. A [vertical] video keeps the player in portrait, fullscreen (⛶) or not.
 * For wide video ⛶ locks landscape; leaving fullscreen while the phone is still sideways ([holdPortrait]) forces
 * portrait until the phone is held upright; then auto-rotate (UNSPECIFIED) is back.
 */
internal fun videoOrientation(fullscreen: Boolean, vertical: Boolean, holdPortrait: Boolean): Int = when {
    vertical -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
    fullscreen -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
    holdPortrait -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
    else -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
}

/** Degrees from `OrientationEventListener` (-1 = unknown/flat): true when the phone is held upright, ±30°. */
internal fun isUprightPortrait(degrees: Int): Boolean = degrees in 0..30 || degrees in 330..359

/** ⛶ — four corner brackets pointing out. Same grid/stroke as UIcons. */
internal val FullscreenIcon: ImageVector by lazy {
    cornersIcon(
        "Fullscreen",
        listOf(
            floatArrayOf(4f, 9f, 4f, 4f, 9f, 4f),
            floatArrayOf(15f, 4f, 20f, 4f, 20f, 9f),
            floatArrayOf(20f, 15f, 20f, 20f, 15f, 20f),
            floatArrayOf(9f, 20f, 4f, 20f, 4f, 15f),
        ),
    )
}

/** Exit fullscreen — four corner brackets pointing in. */
internal val ExitFullscreenIcon: ImageVector by lazy {
    cornersIcon(
        "ExitFullscreen",
        listOf(
            floatArrayOf(4f, 9f, 9f, 9f, 9f, 4f),
            floatArrayOf(15f, 4f, 15f, 9f, 20f, 9f),
            floatArrayOf(20f, 15f, 15f, 15f, 15f, 20f),
            floatArrayOf(9f, 20f, 9f, 15f, 4f, 15f),
        ),
    )
}

/** Each corner is a 3-point polyline (x0,y0, x1,y1, x2,y2) on the 24×24 grid, stroke 2, round caps/joins. */
private fun cornersIcon(name: String, corners: List<FloatArray>): ImageVector =
    ImageVector.Builder(name = name, defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
        .apply {
            corners.forEach { c ->
                path(
                    fill = null,
                    stroke = SolidColor(Color.Black),
                    strokeLineWidth = 2f,
                    strokeLineCap = StrokeCap.Round,
                    strokeLineJoin = StrokeJoin.Round,
                ) {
                    moveTo(c[0], c[1])
                    lineTo(c[2], c[3])
                    lineTo(c[4], c[5])
                }
            }
        }.build()
