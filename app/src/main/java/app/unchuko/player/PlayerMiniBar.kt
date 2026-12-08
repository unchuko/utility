package app.unchuko.player

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.snap
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.unchuko.design.UnchukoTheme
import app.unchuko.design.components.UMiniPlayer
import app.unchuko.design.motion.UMotion
import app.unchuko.design.motion.containerEnter
import app.unchuko.design.motion.containerExit
import app.unchuko.design.motion.fadeThroughEnter
import app.unchuko.design.motion.fadeThroughExit
import org.koin.compose.koinInject

/**
 * Mini player above the tab bar, bound to [PlayerController.nowPlaying]; hidden when nothing is queued. A video
 * with its picture on shows the live [MiniVideoPlayer]; music and audio-only playback keep [UMiniPlayer].
 * Appearing, it rises out of the tab bar (250 ms); leaving, it sinks back (200 ms); switching between the video
 * and the bar fades through. Instant with reduced motion.
 */
@Composable
fun PlayerMiniBar(onOpen: () -> Unit) {
    val controller: PlayerController = koinInject()
    val now by controller.nowPlaying.collectAsStateWithLifecycle()
    val video by controller.video.collectAsStateWithLifecycle()
    val reduced = UnchukoTheme.reducedMotion
    // The last item shown, so the bar keeps its content while it sinks away after a stop.
    val last = remember { LastPlaying() }
    now?.let { last.value = it }
    AnimatedVisibility(
        visible = now != null,
        enter = containerEnter(expandFrom = Alignment.Top, reduced = reduced),
        exit = containerExit(shrinkTowards = Alignment.Top, reduced = reduced),
        label = "miniPlayer",
    ) {
        val playing = now ?: last.value ?: return@AnimatedVisibility
        AnimatedContent(
            targetState = showsMiniVideo(playing.item.kind, video.audioOnly),
            transitionSpec = {
                (fadeThroughEnter(reduced) togetherWith fadeThroughExit(reduced)) using SizeTransform { _, _ ->
                    if (reduced) snap() else UMotion.standardTween(UMotion.MediumMillis)
                }
            },
            label = "miniPlayerKind",
        ) { showsVideo ->
            MiniBarContent(playing, showsVideo, controller, onOpen)
        }
    }
}

@Composable
private fun MiniBarContent(playing: NowPlaying, showsVideo: Boolean, controller: PlayerController, onOpen: () -> Unit) {
    val modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
    if (showsVideo) {
        MiniVideoPlayer(now = playing, onOpen = onOpen, modifier = modifier)
        return
    }
    val (title, subtitle) = miniBarText(playing.item)
    UMiniPlayer(
        title = title,
        subtitle = subtitle,
        artwork = artworkFor(playing.item),
        isPlaying = playing.isPlaying,
        onPlayPause = controller::togglePlayPause,
        onNext = controller::next,
        onClick = onOpen,
        modifier = modifier,
    )
}

private class LastPlaying {
    var value: NowPlaying? = null
}
