package app.unchuko.player

import android.view.SurfaceView
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.unchuko.data.entities.MediaKind
import app.unchuko.design.Radius
import app.unchuko.design.UIcons
import app.unchuko.design.UnchukoTheme
import app.unchuko.design.components.glass
import org.koin.compose.koinInject

/** The mini player shows the live picture only for a video item whose picture is on (not after "Audio"). */
internal fun showsMiniVideo(kind: MediaKind, audioOnly: Boolean): Boolean = kind == MediaKind.Video && !audioOnly

/**
 * Minimized video above the tab bar: the live picture in its own [SurfaceView] (attached through
 * [PlayerController], stale-safe detach), title (generic for hidden items), ▶/❚❚ and ✕ (stop). Tap → [onOpen].
 * Leaving the app while minimized (not in PiP) pauses, like the video screen.
 */
@Composable
fun MiniVideoPlayer(now: NowPlaying, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val controller: PlayerController = koinInject()
    val video by controller.video.collectAsStateWithLifecycle()
    val colors = UnchukoTheme.colors
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(activity, lifecycleOwner) {
        // The activity's lifecycle: leaving the app counts, moving between tabs doesn't.
        val appLifecycle = (activity as? LifecycleOwner ?: lifecycleOwner).lifecycle
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP && activity?.isInPictureInPictureMode != true) controller.pause()
        }
        appLifecycle.addObserver(observer)
        onDispose { appLifecycle.removeObserver(observer) }
    }

    val title = if (now.item.isHidden) HIDDEN_TITLE else now.item.title
    val isPlaying = now.isPlaying && !video.ended
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Radius.lg))
            .shadow(elevation = 8.dp, shape = RoundedCornerShape(Radius.lg))
            .glass(color = colors.glass, alpha = 0.86f)
            .clickable(onClick = onOpen)
            .padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(width = 112.dp, height = 63.dp).clip(RoundedCornerShape(9.dp)).background(Color.Black),
            contentAlignment = Alignment.Center,
        ) {
            val aspect = if (video.width > 0 && video.height > 0) video.width.toFloat() / video.height else 16f / 9f
            Box(Modifier.aspectRatio(aspect)) {
                AndroidView(
                    factory = { ctx -> SurfaceView(ctx).also(controller::attachVideoSurface) },
                    modifier = Modifier.fillMaxSize(),
                    update = { it.keepScreenOn = isPlaying },
                    // Stale-safe: the video screen may already have attached its own surface.
                    onRelease = controller::detachVideoSurface,
                )
            }
        }
        Text(
            text = title,
            style = UnchukoTheme.type.subheadEmphasized,
            color = colors.label,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        MiniButton(if (isPlaying) UIcons.Pause else UIcons.Play, if (isPlaying) "Pause" else "Play") {
            if (video.ended) controller.seekTo(0)
            controller.togglePlayPause()
        }
        MiniButton(UIcons.Close, "Stop", controller::stop)
    }
}

@Composable
private fun MiniButton(icon: ImageVector, description: String, onClick: () -> Unit) {
    Box(
        Modifier.size(40.dp).clip(CircleShape).clickable(onClick = onClick).semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, Modifier.size(24.dp), tint = UnchukoTheme.colors.label)
    }
}
