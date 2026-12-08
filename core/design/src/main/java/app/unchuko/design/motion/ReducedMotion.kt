package app.unchuko.design.motion

import android.content.ContentResolver
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext

/**
 * True when the system "Remove animations" setting is on (animator duration scale 0). Provided by UnchukoTheme;
 * read it to make motion static on frame 1 (pass it to the UMotion helpers as `reduced`).
 */
val LocalReducedMotion = compositionLocalOf { false }

/** True when Settings.Global.ANIMATOR_DURATION_SCALE is 0. */
fun isReducedMotion(resolver: ContentResolver): Boolean =
    Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f

/**
 * The "Remove animations" setting, kept live: a ContentObserver on the setting is registered while this is in the
 * composition and unregistered when it leaves.
 */
@Composable
fun rememberReducedMotion(): Boolean {
    val resolver = LocalContext.current.contentResolver
    var reduced by remember(resolver) { mutableStateOf(isReducedMotion(resolver)) }
    DisposableEffect(resolver) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                reduced = isReducedMotion(resolver)
            }
        }
        resolver.registerContentObserver(Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE), false, observer)
        reduced = isReducedMotion(resolver) // a change between the first read and registering
        onDispose { resolver.unregisterContentObserver(observer) }
    }
    return reduced
}
