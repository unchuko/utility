package app.unchuko.music

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.unchuko.data.entities.LibraryItem
import app.unchuko.data.settings.SettingsStore
import app.unchuko.data.settings.ThemeSettings
import app.unchuko.design.Radius
import app.unchuko.design.UIcons
import app.unchuko.design.UnchukoTheme
import app.unchuko.design.components.UButton
import app.unchuko.design.components.UButtonStyle
import app.unchuko.design.components.USheet
import app.unchuko.design.motion.fadeThrough
import app.unchuko.engine.siteDisplayName
import app.unchuko.player.MediaFiles
import app.unchuko.player.artworkFor
import app.unchuko.player.NowPlaying
import app.unchuko.player.PlayerController
import app.unchuko.nav.Player
import app.unchuko.data.entities.MediaKind
import app.unchuko.player.RepeatMode
import app.unchuko.player.SleepTimer
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.SingletonImageLoader
import coil3.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject
import java.util.Locale

private enum class Panel { Artwork, Lyrics, Queue }

/** Figma `07 Now Playing · Tint from artwork`. */
@Composable
fun NowPlayingScreen(onClose: () -> Unit, onShowVideo: (itemId: Long) -> Unit) {
    // Every way out (Back, grabber, swipe throw, Stop playback, playback ending) pops the back stack: once only,
    // or a second pop would take the screen underneath with it.
    val close = rememberOnce(onClose)
    val controller: PlayerController = koinInject()
    val settings: SettingsStore = koinInject()
    val now by controller.nowPlaying.collectAsStateWithLifecycle()
    val queue by controller.queue.collectAsStateWithLifecycle()
    val sleep by controller.sleepTimer.collectAsStateWithLifecycle()
    val theme by settings.theme.collectAsStateWithLifecycle(ThemeSettings())

    BackHandler(onBack = close)
    WhiteStatusBarIcons()

    val playing = now
    // Close on null only after something was shown: right after play() the controller may still be connecting.
    var seenPlaying by remember { mutableStateOf(false) }
    if (playing != null) seenPlaying = true
    if (playing == null) {
        if (seenPlaying) LaunchedEffect(Unit) { close() }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(ArtworkTint.FALLBACK)))
        return
    }
    // Hidden items: no remote artwork, fallback gradient (Ruling R26).
    val tint = rememberArtworkTint(artworkFor(playing.item), enabled = theme.tintFromArtwork)
    NowPlayingContent(
        now = playing,
        queue = queue,
        tint = tint,
        sleep = sleep,
        controller = controller,
        onClose = close,
        onShowVideo = onShowVideo,
    )
}

@Composable
private fun NowPlayingContent(
    now: NowPlaying,
    queue: List<LibraryItem>,
    tint: List<Color>,
    sleep: SleepTimer?,
    controller: PlayerController,
    onClose: () -> Unit,
    onShowVideo: (itemId: Long) -> Unit,
) {
    val context = LocalContext.current
    val item = now.item
    var panel by remember { mutableStateOf(Panel.Artwork) }
    var menuOpen by remember { mutableStateOf(false) }
    var lyrics by remember(item.id) { mutableStateOf<List<LyricLine>>(emptyList()) }
    LaunchedEffect(item.id) {
        lyrics = MediaFiles.readSidecar(context, item, "lrc")?.let(LrcParser::parse).orEmpty()
        if (lyrics.isEmpty() && panel == Panel.Lyrics) panel = Panel.Artwork
    }
    val reduced = UnchukoTheme.reducedMotion
    val bg = UnchukoTheme.colors.bg
    val swipeOffset = remember { Animatable(0f) }
    val swipeScope = rememberCoroutineScope()

    // As the swipe carries the screen down, the backdrop it reveals fades to the app background (as the video player).
    Box(
        Modifier.fillMaxSize().drawBehind {
            val gone = (swipeOffset.value / size.height).coerceIn(0f, 1f)
            if (gone > 0f) drawRect(bg, alpha = gone)
        },
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .dragToDismiss(swipeOffset, swipeScope, reduced, onDismiss = onClose)
                .graphicsLayer { translationY = swipeOffset.value }
                .background(Brush.verticalGradient(tint))
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Grabber
            Box(
                Modifier
                    .padding(top = 8.dp, bottom = 20.dp)
                    .size(36.dp, 5.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(Color.White.copy(alpha = 0.5f))
                    .clickable(onClick = onClose),
            )

            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                val side: Dp = minOf(334.dp, maxWidth, maxHeight)
                // Artwork / lyrics / queue are peers: they fade through.
                AnimatedContent(
                    targetState = panel,
                    transitionSpec = { fadeThrough(reduced) },
                    contentAlignment = Alignment.Center,
                    label = "nowPlayingPanel",
                ) { shown ->
                    when (shown) {
                        Panel.Artwork -> Artwork(artworkFor(item), side)
                        Panel.Lyrics -> LyricsView(lyrics, now.positionMs, onSeek = controller::seekTo)
                        Panel.Queue -> QueueView(queue, item.id, onPick = { index -> controller.skipTo(index) })
                    }
                }
            }

            Spacer(Modifier.height(24.dp))

            // Title row
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(item.title, style = UnchukoTheme.type.title2, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        item.uploader ?: siteDisplayName(item.site),
                        style = UnchukoTheme.type.body,
                        color = Color.White.copy(alpha = 0.7f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Box(
                    Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.18f))
                        .clickable { menuOpen = true },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(UIcons.More, contentDescription = "More", tint = Color.White, modifier = Modifier.size(18.dp))
                }
            }

            Spacer(Modifier.height(20.dp))
            Scrubber(now.positionMs, now.durationMs, onSeek = controller::seekTo)
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(formatMs(now.positionMs), style = UnchukoTheme.type.caption, color = Color.White.copy(alpha = 0.65f))
                Text(
                    "-" + formatMs((now.durationMs - now.positionMs).coerceAtLeast(0)),
                    style = UnchukoTheme.type.caption,
                    color = Color.White.copy(alpha = 0.65f),
                )
            }

            Spacer(Modifier.height(20.dp))

            // Transport
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TransportIcon(UIcons.Shuffle, "Shuffle", 22.dp, if (now.shuffle) 1f else 0.7f, controller::toggleShuffle)
                TransportIcon(UIcons.Prev, "Previous", 34.dp, 1f, controller::previous)
                Box(
                    Modifier.size(76.dp).clip(CircleShape).background(Color.White).clickable(onClick = controller::togglePlayPause),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        if (now.isPlaying) UIcons.Pause else UIcons.Play,
                        contentDescription = if (now.isPlaying) "Pause" else "Play",
                        tint = tint.getOrElse(1) { ArtworkTint.FALLBACK[1] },
                        modifier = Modifier.size(34.dp),
                    )
                }
                TransportIcon(UIcons.Next, "Next", 34.dp, if (now.hasNext) 1f else 0.4f, controller::next)
                Box(contentAlignment = Alignment.TopEnd) {
                    TransportIcon(UIcons.Repeat, "Repeat", 22.dp, if (now.repeat == RepeatMode.Off) 0.7f else 1f, controller::cycleRepeat)
                    if (now.repeat == RepeatMode.One) {
                        Text("1", style = UnchukoTheme.type.caption2, color = Color.White, fontWeight = FontWeight.Bold)
                    }
                }
            }

            ShowVideoButton(item, backdrop = tint.getOrElse(1) { ArtworkTint.FALLBACK[1] }, onShowVideo = onShowVideo)

            Spacer(Modifier.height(28.dp))

            // Bottom row: lyrics · tv · queue
            Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                val lyricsAlpha = when {
                    lyrics.isEmpty() -> 0.35f
                    panel == Panel.Lyrics -> 1f
                    else -> 0.75f
                }
                TransportIcon(UIcons.Lyrics, "Lyrics", 24.dp, lyricsAlpha) {
                    if (lyrics.isNotEmpty()) panel = if (panel == Panel.Lyrics) Panel.Artwork else Panel.Lyrics
                }
                TransportIcon(UIcons.Tv, "To TV, coming in v2", 24.dp, 0.35f) {}
                TransportIcon(UIcons.Library, "Queue", 24.dp, if (panel == Panel.Queue) 1f else 0.75f) {
                    panel = if (panel == Panel.Queue) Panel.Artwork else Panel.Queue
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }

    if (menuOpen) {
        MoreMenu(
            current = sleep,
            onPick = { controller.setSleepTimer(it) },
            onStop = { controller.stop() },
            onStopped = onClose,
            onDismiss = { menuOpen = false },
        )
    }
}

@Composable
private fun Artwork(model: String?, side: Dp) {
    Box(
        Modifier
            .size(side)
            .shadow(elevation = 24.dp, shape = RoundedCornerShape(Radius.xl), clip = false)
            .clip(RoundedCornerShape(Radius.xl))
            .background(Color.White.copy(alpha = 0.12f)),
        contentAlignment = Alignment.Center,
    ) {
        if (model != null) {
            AsyncImage(model = model, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize())
        } else {
            Icon(UIcons.Music, contentDescription = null, tint = Color.White.copy(alpha = 0.6f), modifier = Modifier.size(96.dp))
        }
    }
}

@Composable
private fun LyricsView(lines: List<LyricLine>, positionMs: Long, onSeek: (Long) -> Unit) {
    val active = LrcParser.activeIndex(lines, positionMs)
    val listState = rememberLazyListState()
    LaunchedEffect(active) { if (active >= 0) listState.animateScrollToItem((active - 2).coerceAtLeast(0)) }
    LazyColumn(state = listState, modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        itemsIndexed(lines) { index, line ->
            Text(
                line.text.ifEmpty { "♪" },
                style = UnchukoTheme.type.title3,
                color = Color.White.copy(alpha = if (index == active) 1f else 0.45f),
                modifier = Modifier.fillMaxWidth().clickable { onSeek(line.timeMs) },
            )
        }
    }
}

/**
 * Lazy-list key of a queue entry. Position plus id: the controller keeps ids unique, but a repeated id must
 * never crash the panel ("Key was already used").
 */
internal fun queueEntryKey(index: Int, id: Long): String = "$index:$id"

@Composable
internal fun QueueView(queue: List<LibraryItem>, currentId: Long, onPick: (Int) -> Unit) {
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        itemsIndexed(queue, key = { index, it -> queueEntryKey(index, it.id) }) { index, entry ->
            val current = entry.id == currentId
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(Radius.md))
                    .background(if (current) Color.White.copy(alpha = 0.14f) else Color.Transparent)
                    .clickable { onPick(index) }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        entry.title,
                        style = if (current) UnchukoTheme.type.subheadEmphasized else UnchukoTheme.type.subhead,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        entry.uploader ?: siteDisplayName(entry.site),
                        style = UnchukoTheme.type.footnote,
                        color = Color.White.copy(alpha = 0.65f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (current) Icon(UIcons.Play, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
            }
        }
    }
}

@Composable
private fun Scrubber(positionMs: Long, durationMs: Long, onSeek: (Long) -> Unit) {
    var dragFraction by remember { mutableStateOf<Float?>(null) }
    val fraction = dragFraction ?: if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    var widthPx by remember { mutableFloatStateOf(1f) }
    Box(
        Modifier
            .fillMaxWidth()
            .height(24.dp)
            .pointerInput(durationMs) {
                widthPx = size.width.toFloat().coerceAtLeast(1f)
                detectTapGestures { offset -> if (durationMs > 0) onSeek((offset.x / widthPx * durationMs).toLong()) }
            }
            .pointerInput(durationMs) {
                widthPx = size.width.toFloat().coerceAtLeast(1f)
                detectHorizontalDragGestures(
                    onDragStart = { dragFraction = (it.x / widthPx).coerceIn(0f, 1f) },
                    onDragEnd = {
                        dragFraction?.let { if (durationMs > 0) onSeek((it * durationMs).toLong()) }
                        dragFraction = null
                    },
                    onDragCancel = { dragFraction = null },
                ) { change, _ -> dragFraction = (change.position.x / widthPx).coerceIn(0f, 1f) }
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(Color.White.copy(alpha = 0.25f))) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(fraction).background(Color.White.copy(alpha = 0.9f)))
        }
    }
}

@Composable
private fun TransportIcon(icon: ImageVector, description: String, size: Dp, alpha: Float, onClick: () -> Unit) {
    Box(
        Modifier.size(maxOf(44.dp, size)).clip(CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = description, tint = Color.White, modifier = Modifier.size(size).alpha(alpha))
    }
}

@Composable
private fun MoreMenu(
    current: SleepTimer?,
    onPick: (SleepTimer?) -> Unit,
    onStop: () -> Unit,
    onStopped: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = UnchukoTheme.colors
    USheet(onDismiss = onDismiss) {
        Text(
            "Sleep timer",
            style = UnchukoTheme.type.footnote,
            color = colors.label2,
            modifier = Modifier.padding(start = 32.dp, top = 8.dp, bottom = 7.dp),
        )
        Column(
            Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(Radius.md)).background(colors.surface),
        ) {
            val options: List<Pair<String, SleepTimer?>> = listOf(
                "Off" to null,
                "15 minutes" to SleepTimer.Minutes(15),
                "30 minutes" to SleepTimer.Minutes(30),
                "60 minutes" to SleepTimer.Minutes(60),
                "End of track" to SleepTimer.EndOfTrack,
            )
            options.forEachIndexed { index, (label, timer) ->
                if (index > 0) Box(Modifier.fillMaxWidth().padding(start = 16.dp).height(0.5.dp).background(colors.separator))
                Row(
                    Modifier.fillMaxWidth().clickable { onPick(timer); dismiss() }.padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(label, style = UnchukoTheme.type.body, color = colors.label, modifier = Modifier.weight(1f))
                    if (timer == current) Icon(UIcons.Check, contentDescription = "Selected", tint = colors.accent, modifier = Modifier.size(20.dp))
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        Box(
            Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(Radius.md)).background(colors.surface)
                .clickable { onStop(); dismiss(onStopped) }.padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            Text("Stop playback", style = UnchukoTheme.type.body, color = colors.danger, textAlign = TextAlign.Start)
        }
        Spacer(Modifier.height(32.dp))
    }
}

/** Gradient stops from the artwork via [ArtworkTint], or the Figma fallback when off / unavailable. */
@Composable
private fun rememberArtworkTint(model: String?, enabled: Boolean): List<Color> {
    val context = LocalContext.current
    var tint by remember(model, enabled) { mutableStateOf(ArtworkTint.FALLBACK) }
    LaunchedEffect(model, enabled) {
        if (!enabled || model == null) return@LaunchedEffect
        val request = ImageRequest.Builder(context).data(model).allowHardware(false).size(128).build()
        val result = SingletonImageLoader.get(context).execute(request)
        val bitmap = (result as? SuccessResult)?.image?.toBitmap() ?: return@LaunchedEffect
        tint = withContext(Dispatchers.Default) { ArtworkTint.from(bitmap) }
    }
    return tint
}

/** Light status-bar icons over the dark gradient while this screen is shown. */
@Composable
private fun WhiteStatusBarIcons() {
    val view = LocalView.current
    DisposableEffect(view) {
        val window = view.context.findActivityWindow()
        val insets = window?.let { WindowCompat.getInsetsController(it, view) }
        val previous = insets?.isAppearanceLightStatusBars
        insets?.isAppearanceLightStatusBars = false
        onDispose { if (previous != null) insets.isAppearanceLightStatusBars = previous }
    }
}

private fun android.content.Context.findActivityWindow(): android.view.Window? {
    var c: android.content.Context? = this
    while (c is android.content.ContextWrapper) {
        if (c is Activity) return c.window
        c = c.baseContext
    }
    return null
}

private fun formatMs(ms: Long): String {
    val s = ms / 1000
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, sec) else String.format(Locale.US, "%d:%02d", m, sec)
}


/**
 * "Show video" (video items only): a frosted-glass pill over the cover gradient. [backdrop] is the gradient's mid
 * stop, the lightest colour this low on the screen (below it fades to FLOOR), so the smoke keeps white text at 4.5:1.
 */
@Composable
internal fun ShowVideoButton(item: LibraryItem, backdrop: Color, onShowVideo: (Long) -> Unit) {
    if (!showVideoAvailable(item)) return
    Spacer(Modifier.height(20.dp))
    UButton(
        text = "Show video",
        onClick = { onShowVideo(item.id) },
        style = UButtonStyle.Glass,
        leadingIcon = UIcons.Film,
        pill = true,
        backdrop = backdrop,
    )
}

/** Now Playing offers "Show video" for videos (hidden ones too: their Now Playing was opened from Hidden items). */
internal fun showVideoAvailable(item: LibraryItem): Boolean = item.kind == MediaKind.Video

/** The video screen for the item already playing; hidden items keep the Hidden-items pass. */
internal fun showVideoRoute(item: LibraryItem): Player = Player(item.id, audioOnly = false, fromHidden = item.isHidden)
