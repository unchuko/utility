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

/** UMiniPlayer above the tab bar, bound to [PlayerController.nowPlaying]; hidden when nothing is queued. */
@Composable
fun PlayerMiniBar(onOpen: () -> Unit) {
    val controller: PlayerController = koinInject()
    val now by controller.nowPlaying.collectAsStateWithLifecycle()
    val playing = now ?: return
    UMiniPlayer(
        title = playing.item.title,
        subtitle = playing.item.uploader ?: siteDisplayName(playing.item.site),
        artwork = artworkFor(playing.item),
        isPlaying = playing.isPlaying,
        onPlayPause = controller::togglePlayPause,
        onNext = controller::next,
        onClick = onOpen,
        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
    )
}
