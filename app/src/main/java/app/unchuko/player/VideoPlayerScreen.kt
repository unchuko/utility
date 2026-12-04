package app.unchuko.player

import android.app.Activity
import android.app.PictureInPictureParams
import android.content.res.Configuration
import android.util.Rational
import android.view.OrientationEventListener
import android.view.SurfaceView
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.app.PictureInPictureModeChangedInfo
import androidx.core.util.Consumer
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.ui.SubtitleView
import app.unchuko.data.entities.LibraryItem
import app.unchuko.design.Radius
import app.unchuko.design.UIcons
import app.unchuko.design.UnchukoTheme
import app.unchuko.ui.formatDuration
import kotlinx.coroutines.delay
import org.koin.compose.koinInject

/** Controls hide this long after the last interaction while playing. */
private const val CONTROLS_HIDE_MS = 3_000L
/** How long the "−10 s" / "+10 s" double-tap hint stays. */
private const val SEEK_HINT_MS = 500L

private val OverlayDim = Color(0x73000000) // rgba(0,0,0,0.45)

/**
 * Video screen (Figma "06 Video Player"): renders the shared [PlaybackService] player into a [SurfaceView] and
 * draws the controls; [PlayerController] does the playing. Leaving the screen (not into PiP) pauses, except
 * after "Audio" ([onAudioOnly]), where playback continues in Now Playing.
 */
@Composable
fun VideoPlayerScreen(item: LibraryItem, onAudioOnly: () -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() as? ComponentActivity }
    val controller: PlayerController = koinInject()
    val lifecycleOwner = LocalLifecycleOwner.current
    val colors = UnchukoTheme.colors

    val video by controller.video.collectAsStateWithLifecycle()
    val nowPlaying by controller.nowPlaying.collectAsStateWithLifecycle()
    val cues by controller.cues.collectAsStateWithLifecycle()
    val current = nowPlaying?.takeIf { it.item.id == item.id }
    val isPlaying = current?.isPlaying == true
    val durationMs = current?.durationMs?.takeIf { it > 0 } ?: ((item.durationSec ?: 0) * 1000L)
    val positionMs = current?.positionMs ?: 0L

    // Auto-PiP (Home / app switch) only while this video is playing; MainActivity applies it.
    val autoPip: AutoPip = koinInject()
    val autoPipAspect = pipAspect(video.width, video.height)
    LaunchedEffect(isPlaying, video.ended, video.audioOnly, autoPipAspect) {
        autoPip.update(autoPipEligible(true, isPlaying && !video.ended, video.audioOnly), autoPipAspect)
    }
    DisposableEffect(autoPip) {
        onDispose { autoPip.update(false, autoPip.aspect) }
    }

    var inPip by remember { mutableStateOf(activity?.isInPictureInPictureMode == true) }
    // Set when "Audio" hands playback to Now Playing: leaving the screen then must not pause.
    var handedOff by remember { mutableStateOf(false) }
    // ⛶ pressed: landscape locked + bars hidden. Rotating to landscape without it is fullscreen too (bars hidden).
    var fullscreenRequested by remember { mutableStateOf(false) }
    // Left fullscreen (⛶ or Back) while sideways: portrait is forced until the phone is held upright.
    var holdPortrait by remember { mutableStateOf(false) }
    val sideways = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    fun exitFullscreen() {
        fullscreenRequested = false
        holdPortrait = true
    }

    var controlsVisible by remember { mutableStateOf(true) }
    var interactions by remember { mutableIntStateOf(0) }
    var scrub by remember { mutableStateOf<Float?>(null) }
    var hint by remember { mutableIntStateOf(0) } // -1 back, +1 forward, 0 none
    var hintKey by remember { mutableIntStateOf(0) }
    val paused = !isPlaying || video.ended
    val holdControls = paused || scrub != null || video.isBuffering
    fun interacted() {
        interactions++
    }

    // Paused or ended: controls come back and stay.
    LaunchedEffect(paused) { if (paused) controlsVisible = true }
    LaunchedEffect(controlsVisible, interactions, holdControls) {
        if (controlsVisible && !holdControls) {
            delay(CONTROLS_HIDE_MS)
            controlsVisible = false
        }
    }
    LaunchedEffect(hintKey) {
        if (hint != 0) {
            delay(SEEK_HINT_MS)
            hint = 0
        }
    }

    BackHandler(onBack = onClose)
    // Registered later, so it wins while enabled: Back from fullscreen (⛶ or rotated) only leaves fullscreen.
    BackHandler(enabled = !inPip && (fullscreenRequested || sideways)) { exitFullscreen() }
    // Leaving the player by any path restores the orientation and the system bars.
    DisposableEffect(activity) {
        onDispose { activity?.setVideoFullscreen(false) }
    }
    // While portrait is forced, watch the sensor; once the phone is upright, hand rotation back to the system.
    DisposableEffect(activity, holdPortrait) {
        if (activity == null || !holdPortrait) return@DisposableEffect onDispose {}
        val listener = object : OrientationEventListener(activity) {
            override fun onOrientationChanged(degrees: Int) {
                if (isUprightPortrait(degrees)) holdPortrait = false
            }
        }
        // No sensor: portrait stays forced until the screen is left (onDispose above restores UNSPECIFIED).
        if (listener.canDetectOrientation()) listener.enable()
        onDispose { listener.disable() }
    }

    // PiP: controls hidden. Leaving the app (not into PiP), or dismissing the PiP window, pauses.
    // The activity's lifecycle, not the nav entry's: popping the entry on "Audio" must not count as leaving the app.
    DisposableEffect(activity, lifecycleOwner) {
        val appLifecycle = (activity ?: lifecycleOwner).lifecycle
        val pipListener = Consumer<PictureInPictureModeChangedInfo> { info ->
            inPip = info.isInPictureInPictureMode
            if (!info.isInPictureInPictureMode && !handedOff && !appLifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                controller.pause()
            }
        }
        activity?.addOnPictureInPictureModeChangedListener(pipListener)
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP && !handedOff && activity?.isInPictureInPictureMode != true) {
                controller.pause()
            }
        }
        appLifecycle.addObserver(observer)
        onDispose {
            activity?.removeOnPictureInPictureModeChangedListener(pipListener)
            appLifecycle.removeObserver(observer)
        }
    }
    // Leaving the screen (back, another tab) pauses; PlayerController saves the position on pause.
    DisposableEffect(Unit) {
        onDispose { if (!handedOff) controller.pause() }
    }

    val playPause = {
        if (video.ended) controller.seekTo(0)
        controller.togglePlayPause()
        interacted()
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
        val landscape = maxWidth > maxHeight
        val fullscreen = inPip || landscape || fullscreenRequested
        LaunchedEffect(activity, fullscreenRequested, holdPortrait, landscape) {
            val a = activity ?: return@LaunchedEffect
            a.requestedOrientation = videoOrientation(fullscreenRequested, holdPortrait)
            // Rotated to landscape without ⛶: no orientation lock, but the bars still hide.
            a.setSystemBarsHidden(fullscreenRequested || (landscape && !holdPortrait))
        }
        Column(Modifier.fillMaxSize().background(if (fullscreen) Color.Black else colors.bg)) {
            val stageModifier = if (fullscreen) {
                Modifier.fillMaxSize()
            } else {
                Modifier.fillMaxWidth().background(Color.Black).windowInsetsPadding(WindowInsets.statusBars)
                    .aspectRatio(16f / 9f)
            }
            Box(stageModifier, contentAlignment = Alignment.Center) {
                val aspect = if (video.width > 0 && video.height > 0) video.width.toFloat() / video.height else 16f / 9f
                Box(Modifier.aspectRatio(aspect)) {
                    AndroidView(
                        factory = { ctx -> SurfaceView(ctx).also(controller::attachVideoSurface) },
                        modifier = Modifier.fillMaxSize(),
                        update = { it.keepScreenOn = isPlaying },
                        // The controller holds the view until detached; a newer view may already own the player.
                        onRelease = controller::detachVideoSurface,
                    )
                    AndroidView(
                        factory = { ctx ->
                            SubtitleView(ctx).apply {
                                setUserDefaultStyle()
                                setUserDefaultTextSize()
                            }
                        },
                        modifier = Modifier.fillMaxSize(),
                        update = { it.setCues(cues) },
                    )
                }
                if (!inPip) {
                    // Gestures sit above the picture and below the controls' buttons.
                    Box(
                        Modifier.matchParentSize().pointerInput(Unit) {
                            detectTapGestures(
                                onTap = {
                                    controlsVisible = !controlsVisible
                                    interacted()
                                },
                                onDoubleTap = { offset ->
                                    val direction = if (offset.x < size.width / 2f) -1 else 1
                                    controller.seekBy(direction * SEEK_STEP_MS)
                                    hint = direction
                                    hintKey++
                                    interacted()
                                },
                            )
                        },
                    )
                    Fade(visible = controlsVisible, durationMs = 200, modifier = Modifier.matchParentSize()) {
                        VideoControls(
                            isPlaying = isPlaying && !video.ended,
                            positionMs = scrub?.let { (it * durationMs).toLong() } ?: positionMs,
                            durationMs = durationMs,
                            fraction = scrub ?: if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f,
                            onBack = { controller.seekBy(-SEEK_STEP_MS); interacted() },
                            onPlayPause = playPause,
                            onForward = { controller.seekBy(SEEK_STEP_MS); interacted() },
                            fullscreen = fullscreen,
                            onFullscreen = {
                                if (fullscreen) {
                                    exitFullscreen()
                                } else {
                                    fullscreenRequested = true
                                    holdPortrait = false
                                }
                                interacted()
                            },
                            onScrub = { scrub = it },
                            onScrubEnd = { fraction ->
                                if (fraction != null && durationMs > 0) controller.seekTo((fraction * durationMs).toLong())
                                scrub = null
                                interacted()
                            },
                        )
                    }
                    SeekHints(hint)
                }
                if (video.isBuffering) CircularProgressIndicator(color = Color.White, modifier = Modifier.size(40.dp))
            }
            if (!fullscreen) {
                VideoInfo(
                    item = item,
                    video = video,
                    onPip = {
                        controlsVisible = false
                        activity?.enterPip(pipAspect(video.width, video.height))
                    },
                    onSubtitles = controller::cycleSubtitle,
                    onSpeed = controller::cycleSpeed,
                    onAudio = {
                        handedOff = true
                        onAudioOnly()
                    },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun VideoControls(
    isPlaying: Boolean,
    positionMs: Long,
    durationMs: Long,
    fraction: Float,
    onBack: () -> Unit,
    onPlayPause: () -> Unit,
    onForward: () -> Unit,
    fullscreen: Boolean,
    onFullscreen: () -> Unit,
    onScrub: (Float) -> Unit,
    onScrubEnd: (Float?) -> Unit,
) {
    Box(
        Modifier.fillMaxSize().background(
            Brush.verticalGradient(
                0f to Color(0x73000000),
                0.4f to Color(0x26000000),
                0.6f to Color(0x26000000),
                1f to Color(0x99000000),
            ),
        )
            // Fullscreen: the gradient stays edge to edge, the controls keep clear of cutouts and revealed bars.
            .then(if (fullscreen) Modifier.windowInsetsPadding(WindowInsets.safeDrawing) else Modifier),
    ) {
        Row(
            Modifier.align(Alignment.Center),
            horizontalArrangement = Arrangement.spacedBy(40.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TransportButton(UIcons.Prev, "Back 10 seconds", onBack)
            Box(
                Modifier.size(64.dp).clip(CircleShape).background(OverlayDim).clickable(onClick = onPlayPause)
                    .semantics { contentDescription = if (isPlaying) "Pause" else "Play" },
                contentAlignment = Alignment.Center,
            ) {
                Icon(if (isPlaying) UIcons.Pause else UIcons.Play, null, Modifier.size(30.dp), tint = Color.White)
            }
            TransportButton(UIcons.Next, "Forward 10 seconds", onForward)
        }
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 10.dp)) {
            Scrubber(fraction, onScrub, onScrubEnd)
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val style = UnchukoTheme.type.caption.copy(fontWeight = FontWeight.Medium)
                Text(formatTime(positionMs), style = style, color = Color.White)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(formatTime(durationMs), style = style, color = Color.White)
                    Box(
                        Modifier.padding(start = 4.dp).size(36.dp).clip(CircleShape).clickable(onClick = onFullscreen)
                            .semantics { contentDescription = if (fullscreen) "Exit full screen" else "Full screen" },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            if (fullscreen) ExitFullscreenIcon else FullscreenIcon,
                            null,
                            Modifier.size(22.dp),
                            tint = Color.White,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TransportButton(icon: ImageVector, description: String, onClick: () -> Unit) {
    Box(
        Modifier.size(44.dp).clip(CircleShape).clickable(onClick = onClick).semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, Modifier.size(28.dp), tint = Color.White)
    }
}

/** Track + fill + knob; drag shows the preview time, release seeks ([onEnd] gets null if the drag was cancelled). */
@Composable
private fun Scrubber(fraction: Float, onScrub: (Float) -> Unit, onEnd: (Float?) -> Unit) {
    val currentOnScrub by rememberUpdatedState(onScrub)
    val currentOnEnd by rememberUpdatedState(onEnd)
    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .height(24.dp)
            .semantics { contentDescription = "Seek" }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    fun at(x: Float) = if (size.width > 0) (x / size.width).coerceIn(0f, 1f) else 0f
                    var f = at(down.position.x)
                    currentOnScrub(f)
                    var released = false
                    try {
                        while (true) {
                            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            change.consume()
                            if (!change.pressed) {
                                released = true
                                break
                            }
                            f = at(change.position.x)
                            currentOnScrub(f)
                        }
                    } finally {
                        currentOnEnd(if (released) f else null)
                    }
                }
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.3f)))
        Box(Modifier.fillMaxWidth(fraction).height(4.dp).clip(CircleShape).background(Color.White))
        Box(Modifier.offset(x = maxWidth * fraction - 6.dp).size(12.dp).clip(CircleShape).background(Color.White))
    }
}

@Composable
private fun SeekHints(hint: Int) {
    Row(Modifier.fillMaxSize()) {
        listOf(-1 to "−10 s", 1 to "+10 s").forEach { (direction, label) ->
            Box(Modifier.weight(1f).fillMaxSize(), contentAlignment = Alignment.Center) {
                Fade(visible = hint == direction, durationMs = 250) {
                    Text(
                        label,
                        style = UnchukoTheme.type.footnote.copy(fontWeight = FontWeight.SemiBold),
                        color = Color.White,
                        modifier = Modifier.clip(RoundedCornerShape(Radius.full)).background(OverlayDim)
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun VideoInfo(
    item: LibraryItem,
    video: VideoState,
    onPip: () -> Unit,
    onSubtitles: () -> Unit,
    onSpeed: () -> Unit,
    onAudio: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = UnchukoTheme.colors
    val type = UnchukoTheme.type
    Column(
        modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 32.dp),
    ) {
        Text(item.title, style = type.title3, color = colors.label)
        Spacer(Modifier.height(4.dp))
        Text(metaLine(item), style = type.footnote, color = colors.label2)
        Spacer(Modifier.height(16.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ActionTile(UIcons.Pip, "PiP", "Picture in picture", onPip)
            ActionTile(
                UIcons.Subtitles,
                video.subtitle?.uppercase() ?: "CC",
                "Subtitles",
                onSubtitles,
                enabled = video.subtitles.isNotEmpty(),
                on = video.subtitle != null,
            )
            ActionTile(UIcons.Sparkles, speedLabel(video.speed), "Playback speed", onSpeed)
            ActionTile(UIcons.Music, "Audio", "Audio only", onAudio)
            ActionTile(UIcons.Tv, "To TV", "To TV, coming in v2", {}, enabled = false)
        }
    }
}

@Composable
private fun RowScope.ActionTile(
    icon: ImageVector,
    label: String,
    description: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    on: Boolean = false,
) {
    val colors = UnchukoTheme.colors
    Column(
        Modifier
            .weight(1f)
            .alpha(if (enabled) 1f else 0.4f)
            .clip(RoundedCornerShape(Radius.md))
            .background(if (on) colors.accent else colors.surface)
            .clickable(enabled = enabled, onClick = onClick)
            .semantics { contentDescription = description }
            .padding(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(icon, null, Modifier.size(22.dp), tint = if (on) colors.onAccent else colors.accent)
        Text(
            label,
            style = UnchukoTheme.type.caption.copy(fontWeight = FontWeight.Medium, fontSize = 12.sp),
            color = if (on) colors.onAccent else colors.label,
            maxLines = 1,
            overflow = TextOverflow.Clip,
        )
    }
}

/** "m:ss" / "h:mm:ss". */
private fun formatTime(ms: Long): String = formatDuration((ms.coerceAtLeast(0) / 1000).toInt())

private fun Activity.enterPip(aspect: Rational) {
    val params = PictureInPictureParams.Builder().setAspectRatio(aspect).build()
    try {
        enterPictureInPictureMode(params)
    } catch (_: IllegalStateException) {
        // PiP unsupported or disabled by the user.
    }
}

/** Fade in/out without a layout scope (AnimatedVisibility's Row/Column overloads would otherwise be picked). */
@Composable
private fun Fade(visible: Boolean, durationMs: Int, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = fadeIn(tween(durationMs)),
        exit = fadeOut(tween(durationMs)),
    ) { content() }
}
