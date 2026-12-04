package app.unchuko.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import org.koin.compose.koinInject

/**
 * Minimize (⌄, swipe down, Back) is only offered when popping the Player route lands on a tab screen, where the
 * mini player shows. Elsewhere (e.g. Hidden items) the video would play invisibly, so those actions close and pause.
 */
fun canMinimize(previousRouteIsTab: Boolean): Boolean = previousRouteIsTab

/**
 * Leaving the app pauses a video whose picture is on (not music / audio-only) while the video screen is not on
 * top (it applies its own rule) and the activity is not in PiP.
 */
fun shouldPauseOnStop(hasVideoPicture: Boolean, playerOnTop: Boolean, inPip: Boolean): Boolean =
    hasVideoPicture && !playerOnTop && !inPip

/**
 * Always composed by the app shell: applies [shouldPauseOnStop] on the activity's ON_STOP, so a minimized video
 * pauses whether or not the mini player is on screen.
 */
@Composable
fun PauseMinimizedVideoOnStop(playerOnTop: Boolean) {
    val controller: PlayerController = koinInject()
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val lifecycleOwner = LocalLifecycleOwner.current
    val onTop by rememberUpdatedState(playerOnTop)
    DisposableEffect(activity, lifecycleOwner) {
        // The activity's lifecycle: leaving the app counts, navigating inside it doesn't.
        val appLifecycle = (activity as? LifecycleOwner ?: lifecycleOwner).lifecycle
        val observer = LifecycleEventObserver { _, event ->
            if (event != Lifecycle.Event.ON_STOP) return@LifecycleEventObserver
            val item = controller.nowPlaying.value?.item ?: return@LifecycleEventObserver
            val picture = showsMiniVideo(item.kind, controller.video.value.audioOnly)
            if (shouldPauseOnStop(picture, onTop, activity?.isInPictureInPictureMode == true)) controller.pause()
        }
        appLifecycle.addObserver(observer)
        onDispose { appLifecycle.removeObserver(observer) }
    }
}
