package app.unchuko.player

import android.app.Activity
import android.app.PictureInPictureParams
import android.content.res.Configuration
import android.util.Rational
import android.view.OrientationEventListener
import android.view.SurfaceView
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.app.PictureInPictureModeChangedInfo
import androidx.core.util.Consumer
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.ui.SubtitleView
import app.unchuko.data.entities.LibraryItem
import app.unchuko.design.UnchukoTheme
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import org.koin.compose.koinInject

/** Controls hide this long after the last interaction while playing. */
private const val CONTROLS_HIDE_MS = 3_000L
/** How long the "−10 s" / "+10 s" double-tap hint stays. */
private const val SEEK_HINT_MS = 500L

/**
 * Video screen (Figma "06 Video Player"): renders the shared [PlaybackService] player into a [SurfaceView] and
 * draws the controls; [PlayerController] does the playing. Leaving the screen (not into PiP) pauses, except
 * after "Audio" ([onAudioOnly]), where playback continues in Now Playing, and on minimize, where it continues in
 * the [MiniVideoPlayer]. ⌄ and Back (when not fullscreen) minimize if [canMinimize] (the screen below
 * is a tab screen, where the mini player shows); otherwise they close and pause. Both leave via [onClose].
 * Vertical swipes: down minimizes (only if [canMinimize]), up enters fullscreen; in fullscreen down exits it.
 */
@Composable
fun VideoPlayerScreen(item: LibraryItem, onAudioOnly: () -> Unit, onClose: () -> Unit, canMinimize: Boolean) {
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
    // This screen instance's owner token: a screen that is fading out must not reset the next one's state.
    val owner = remember { Any() }
    DisposableEffect(autoPip, owner) {
        autoPip.claim(owner)
        onDispose {
            // Auto-PiP, orientation and system bars are shared: only the current owner resets them.
            if (autoPip.release(owner)) activity?.setVideoFullscreen(false)
        }
    }
    val autoPipAspect = pipAspect(video.width, video.height)
    // Set on minimize: the video keeps playing in the mini player, so leaving the screen must not pause.
    var minimized by remember { mutableStateOf(false) }
    LaunchedEffect(isPlaying, video.ended, video.audioOnly, autoPipAspect, minimized) {
        autoPip.update(autoPipEligible(!minimized, isPlaying && !video.ended, video.audioOnly), autoPipAspect, owner)
    }

    var inPip by remember { mutableStateOf(activity?.isInPictureInPictureMode == true) }
    // Set when "Audio" hands playback to Now Playing: leaving the screen then must not pause.
    var handedOff by remember { mutableStateOf(false) }
    var leaving by remember { mutableStateOf(false) }
    // ⌄ / swipe down / Back: minimize when the mini player will show, else close (dispose pauses).
    fun leave() {
        if (leaving) return
        leaving = true
        if (canMinimize) {
            minimized = true
            // Home during the exit animation must not auto-enter PiP for a screen that is going away.
            autoPip.update(false, autoPip.aspect, owner)
        }
        onClose()
    }
    // ⛶ pressed: landscape locked + bars hidden. Rotating to landscape without it is fullscreen too (bars hidden).
    var fullscreenRequested by remember { mutableStateOf(false) }
    // Left fullscreen (⛶ or Back) while sideways: portrait is forced until the phone is held upright.
    var holdPortrait by remember { mutableStateOf(false) }
    val sideways = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    // 9:16 / square: the player stays portrait (⛶ only hides the bars); dispose restores UNSPECIFIED.
    val vertical = isVerticalVideo(video.width, video.height)
    fun exitFullscreen() {
        fullscreenRequested = false
        holdPortrait = !vertical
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

    // Back minimizes when it can (owner-approved behavior change); ✕ on the mini player is the explicit stop.
    BackHandler { leave() }
    // Registered later, so it wins while enabled: Back from fullscreen (⛶ or rotated) only leaves fullscreen.
    BackHandler(enabled = !inPip && (fullscreenRequested || sideways)) { exitFullscreen() }
    // Leaving the player by any path restores the orientation and the system bars (owner effect above).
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
    // Leaving the screen any other way pauses; PlayerController saves the position on pause.
    DisposableEffect(Unit) {
        onDispose { if (!handedOff && !minimized) controller.pause() }
    }

    // Vertical swipes (YouTube-style): normal → down minimizes, up enters fullscreen; fullscreen → down exits.
    // The content follows the finger; the gesture reads current state through these stable lambdas.
    val swipeOffset = remember { Animatable(0f) }
    val swipeScope = rememberCoroutineScope()
    val infoScroll = rememberScrollState()
    var stageBottomPx by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    val performSwipe by rememberUpdatedState { action: SwipeAction ->
        when (action) {
            SwipeAction.Minimize -> leave()
            SwipeAction.EnterFullscreen -> {
                fullscreenRequested = true
                holdPortrait = false
            }
            SwipeAction.ExitFullscreen -> exitFullscreen()
            SwipeAction.None -> Unit
        }
    }
    val canMinimizeNow by rememberUpdatedState(canMinimize)

    val playPause = {
        if (video.ended) controller.seekTo(0)
        controller.togglePlayPause()
        interacted()
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
        val landscape = maxWidth > maxHeight
        val fullscreen = inPip || landscape || fullscreenRequested
        LaunchedEffect(activity, fullscreenRequested, vertical, holdPortrait, landscape) {
            val a = activity ?: return@LaunchedEffect
            // A screen fading out (another video screen took over) leaves the window alone.
            if (!autoPip.isOwner(owner)) return@LaunchedEffect
            a.requestedOrientation = videoOrientation(fullscreenRequested, vertical, holdPortrait)
            // Rotated to landscape without ⛶: no orientation lock, but the bars still hide.
            a.setSystemBarsHidden(fullscreenRequested || (landscape && !holdPortrait))
        }
        val fullscreenNow by rememberUpdatedState(fullscreen)
        val heightNow by rememberUpdatedState(constraints.maxHeight)
        val canClaimSwipe = remember {
            { down: Offset, downward: Boolean ->
                if (fullscreenNow) {
                    // Only down exits; edges are left to the transient system bars.
                    val edge = with(density) { SWIPE_EDGE_DP.dp.toPx() }
                    downward && down.y > edge && down.y < heightNow - edge
                } else if (down.y < stageBottomPx) {
                    // Stage / controls: up → fullscreen; down → minimize only if it can.
                    !downward || canMinimizeNow
                } else {
                    // Info area: only a down swipe while scrolled to the top (otherwise it scrolls).
                    downward && canMinimizeNow && infoScroll.value == 0
                }
            }
        }
        val onSwipeRelease = remember {
            { drag: Float, velocity: Float, height: Float ->
                swipeAction(drag, height, velocity, density.density, fullscreenNow, canMinimizeNow)
                    .also { performSwipe(it) }
            }
        }
        Column(
            Modifier.fillMaxSize()
                // Vertical swipes anywhere on the player (stage, controls, info); not in PiP.
                .verticalSwipes(
                    enabled = !inPip,
                    offset = swipeOffset,
                    scope = swipeScope,
                    canClaim = canClaimSwipe,
                    onRelease = onSwipeRelease,
                )
                .offset { IntOffset(0, swipeOffset.value.roundToInt()) }
                .background(if (fullscreen) Color.Black else colors.bg),
        ) {
            val stageModifier = if (fullscreen) {
                Modifier.fillMaxSize()
            } else {
                Modifier.fillMaxWidth().onSizeChanged { stageBottomPx = it.height }.background(Color.Black)
                    .windowInsetsPadding(WindowInsets.statusBars).aspectRatio(16f / 9f)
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
                            onLeave = ::leave,
                            minimizes = canMinimize,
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
                    scrollState = infoScroll,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

private fun Activity.enterPip(aspect: Rational) {
    val params = PictureInPictureParams.Builder().setAspectRatio(aspect).build()
    try {
        enterPictureInPictureMode(params)
    } catch (_: IllegalStateException) {
        // PiP unsupported or disabled by the user.
    }
}

