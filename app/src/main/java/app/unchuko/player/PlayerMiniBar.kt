package app.unchuko.player

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.unchuko.design.components.UMiniPlayer
import app.unchuko.engine.siteDisplayName
import org.koin.compose.koinInject

/**
 * Mini player above the tab bar, bound to [PlayerController.nowPlaying]; hidden when nothing is queued. A video
 * with its picture on shows the live [MiniVideoPlayer]; music and audio-only playback keep [UMiniPlayer].
 */
@Composable
fun PlayerMiniBar(onOpen: () -> Unit) {
    val controller: PlayerController = koinInject()
    val now by controller.nowPlaying.collectAsStateWithLifecycle()
    val video by controller.video.collectAsStateWithLifecycle()
    val playing = now ?: return
    val modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
    if (showsMiniVideo(playing.item.kind, video.audioOnly)) {
        MiniVideoPlayer(now = playing, onOpen = onOpen, modifier = modifier)
        return
    }
    UMiniPlayer(
        title = playing.item.title,
        subtitle = playing.item.uploader ?: siteDisplayName(playing.item.site),
        artwork = artworkFor(playing.item),
        isPlaying = playing.isPlaying,
        onPlayPause = controller::togglePlayPause,
        onNext = controller::next,
        onClick = onOpen,
        modifier = modifier,
    )
}
