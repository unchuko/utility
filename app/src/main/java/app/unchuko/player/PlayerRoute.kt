package app.unchuko.player

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.unchuko.data.dao.LibraryDao
import app.unchuko.data.entities.LibraryItem
import app.unchuko.data.entities.MediaKind
import app.unchuko.design.UnchukoTheme
import app.unchuko.design.components.UButton
import kotlinx.coroutines.flow.first
import org.koin.compose.koinInject

/** What the Player route resolved the item to. */
private sealed interface PlayerTarget {
    data object Loading : PlayerTarget
    data object Missing : PlayerTarget
    data object Hidden : PlayerTarget
    data class Unsupported(val item: LibraryItem) : PlayerTarget
    data class Video(val item: LibraryItem) : PlayerTarget
}

/**
 * Player route: Audio items, and videos opened with [audioOnly], go to Now Playing; videos play on the same
 * Media3 player in [VideoPlayerScreen]; anything else offers "Open with…".
 */
@Composable
fun PlayerRoute(
    itemId: Long,
    audioOnly: Boolean,
    onClose: () -> Unit,
    onOpenNowPlaying: () -> Unit,
    fromHidden: Boolean = false,
    canMinimize: Boolean = false,
    /** Leaves after a swipe down threw the video screen off the bottom (minimized). */
    onSwipedAway: () -> Unit = onClose,
) {
    val context = LocalContext.current
    val library: LibraryDao = koinInject()
    val controller: PlayerController = koinInject()
    var target by remember { mutableStateOf<PlayerTarget>(PlayerTarget.Loading) }
    // True once this back stack entry has opened its video: a re-run (activity recreation, process restore)
    // must attach to the running queue, not restart the entry's first video on its own.
    var opened by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(itemId, audioOnly) {
        val item = library.byId(itemId)
        target = when {
            item == null -> PlayerTarget.Missing
            playerRefuses(item.isHidden, fromHidden) -> PlayerTarget.Hidden
            item.kind == MediaKind.Audio || audioOnly -> {
                controller.play(item, audioOnly = audioOnly, queue = musicQueue(library, item))
                onOpenNowPlaying()
                return@LaunchedEffect
            }
            !MediaFiles.isPlayable(MediaFiles.extensionOf(context, item)) -> {
                // A queue (bulk Play) that starts on a video this phone can't play: skip it, show the next one.
                // (On a re-run it was skipped already: keep showing the video the queue plays.)
                val skipped = skipUnplayableQueued(controller, item)
                    ?: controller.nowPlaying.value?.item?.takeIf { opened && it.kind == MediaKind.Video }
                if (skipped != null) {
                    opened = true
                    PlayerTarget.Video(skipped)
                } else {
                    PlayerTarget.Unsupported(item)
                }
            }
            else -> {
                // Mini player tap or "Show video": the same item is still loaded, so reattach, no restart.
                val now = controller.nowPlaying.value
                val action = reopenAction(
                    now?.item?.id, controller.video.value.ended, item.id,
                    rerun = opened, queueIds = controller.queue.value.map { it.id },
                )
                opened = true
                when (action) {
                    ReopenAction.Reattach -> {
                        controller.setAudioOnly(false)
                        if (now?.isPlaying != true) controller.togglePlayPause()
                    }
                    ReopenAction.PlayVideo -> controller.playVideo(item)
                }
                PlayerTarget.Video(item)
            }
        }
    }

    when (val t = target) {
        PlayerTarget.Loading -> Box(Modifier.fillMaxSize().background(Color.Black))
        PlayerTarget.Missing -> PlayerMessageScreen("This item is no longer in your library", null, onClose)
        PlayerTarget.Hidden -> PlayerMessageScreen("This item is hidden", null, onClose)
        is PlayerTarget.Unsupported -> PlayerMessageScreen(
            "Can't play this format here",
            if (t.item.contentUri.startsWith("content://")) ({ openWith(context, t.item) }) else null,
            onClose,
        )
        is PlayerTarget.Video -> {
            // A queue of videos (bulk Play from the Library) moves on by itself: show whichever is playing.
            val now by controller.nowPlaying.collectAsStateWithLifecycle()
            val queue by controller.queue.collectAsStateWithLifecycle()
            val shown = videoShown(t.item, now?.item, queue)
            VideoPlayerScreen(
                item = shown,
                onAudioOnly = {
                    controller.setAudioOnly(true)
                    onOpenNowPlaying()
                },
                onClose = onClose,
                canMinimize = canMinimize,
                onOpenWith = if (shown.contentUri.startsWith("content://")) ({ openWith(context, shown) }) else null,
                onSwipedAway = onSwipedAway,
            )
        }
    }
}

/**
 * The video the screen shows: the one it was opened on, or, once the queue it belongs to advanced to another
 * video, that one. Anything else (an audio item, a different queue, nothing playing) keeps [opened].
 */
internal fun videoShown(opened: LibraryItem, playing: LibraryItem?, queue: List<LibraryItem>): LibraryItem {
    if (playing == null || playing.id == opened.id || playing.kind != MediaKind.Video) return opened
    val sameQueue = queue.any { it.id == opened.id } && queue.any { it.id == playing.id }
    return if (sameQueue) playing else opened
}

/** Hidden items only play when opened from Hidden items (the route's fromHidden flag). */
internal fun playerRefuses(isHidden: Boolean, fromHidden: Boolean): Boolean = isHidden && !fromHidden

/** How the Player route opens a video: keep the current playback, or (re)start it. */
enum class ReopenAction { Reattach, PlayVideo }

/**
 * [ReopenAction.Reattach] when [itemId] is the item already loaded and not ended (mini player tap, "Show video"
 * after Audio): the screen just shows the picture again, same position and subtitles. Otherwise
 * [ReopenAction.PlayVideo] (re)starts it, resuming where it was left per the resume policy.
 * On a [rerun] of the same route (recreation, process restore) an [itemId] still in the queue ([queueIds])
 * also reattaches: the queue may have moved on to a later video, and restarting would collapse it.
 */
fun reopenAction(
    nowPlayingId: Long?,
    ended: Boolean,
    itemId: Long,
    rerun: Boolean = false,
    queueIds: Collection<Long> = emptyList(),
): ReopenAction {
    val loaded = nowPlayingId == itemId || (rerun && itemId in queueIds)
    return if (loaded && !ended) ReopenAction.Reattach else ReopenAction.PlayVideo
}

/**
 * When [item] (unplayable here) is the current item of a longer queue, drops it so playback moves on, and
 * returns the video now current, for the screen to show. Null otherwise (show "Can't play this format").
 */
private fun skipUnplayableQueued(controller: PlayerController, item: LibraryItem): LibraryItem? {
    if (controller.nowPlaying.value?.item?.id != item.id || controller.queue.value.size < 2) return null
    controller.removeFromQueue(setOf(item.id))
    return controller.nowPlaying.value?.item?.takeIf { it.kind == MediaKind.Video }
}

/** Audio items play as a gapless queue: the chosen item, then the rest of the visible music library. */
private suspend fun musicQueue(library: LibraryDao, item: LibraryItem): List<LibraryItem> {
    if (item.kind != MediaKind.Audio || item.isHidden) return listOf(item)
    val all = library.observeVisible(MediaKind.Audio, null, null).first()
    val index = all.indexOfFirst { it.id == item.id }
    return if (index < 0) listOf(item) else all.drop(index) + all.take(index)
}

@Composable
private fun PlayerMessageScreen(message: String, onOpenWith: (() -> Unit)?, onClose: () -> Unit) {
    val colors = UnchukoTheme.colors
    BackHandler(onBack = onClose)
    Column(
        Modifier.fillMaxSize().background(colors.bg).windowInsetsPadding(WindowInsets.safeDrawing).padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(message, style = UnchukoTheme.type.headline, color = colors.label, textAlign = TextAlign.Center)
        if (onOpenWith != null) UButton(text = "Open with…", onClick = onOpenWith)
    }
}

private fun openWith(context: Context, item: LibraryItem) {
    val uri = Uri.parse(item.contentUri)
    val view = Intent(Intent.ACTION_VIEW)
        .setDataAndType(uri, context.contentResolver.getType(uri) ?: "*/*")
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    try {
        context.startActivity(Intent.createChooser(view, "Open with…").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: android.content.ActivityNotFoundException) {
        // No app can open it; nothing more to offer.
    }
}

internal tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
