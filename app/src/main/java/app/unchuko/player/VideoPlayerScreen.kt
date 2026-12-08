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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.app.PictureInPictureModeChangedInfo
import androidx.core.util.Consumer
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.SubtitleView
import app.unchuko.data.entities.LibraryItem
import app.unchuko.design.UnchukoTheme
import app.unchuko.design.components.UButton
import app.unchuko.design.components.UButtonStyle
import app.unchuko.design.motion.LocalReducedMotion
import kotlinx.coroutines.delay
import org.koin.compose.koinInject
import kotlin.math.roundToInt

/** Controls hide this long after the last interaction while playing. */
private const val CONTROLS_HIDE_MS = 3_000L
/** How long the "−10 s" / "+10 s" double-tap hint stays. */
private const val SEEK_HINT_MS = 500L
/** How long "Zoomed to fill" / "Original" stays after a pinch. */
private const val ZOOM_LABEL_MS = 1_000L
/** Test tag of the picture's frame (its bounds show the zoom). */
internal const val VIDEO_FRAME_TAG = "video_frame"

/**
 * Video screen (Figma "06 Video Player"): renders the shared [PlaybackService] player into a [SurfaceView] and
 * draws the controls; [PlayerController] does the playing. Leaving the screen (not into PiP) pauses, except
 * after "Audio" ([onAudioOnly]), where playback continues in Now Playing, and on minimize, where it continues in
 * the [MiniVideoPlayer]. ⌄ and Back (when not fullscreen) minimize if [canMinimize] (the screen below
 * is a tab screen, where the mini player shows); otherwise they close and pause. Both leave via [onClose].
 * Vertical swipes: down minimizes (only if [canMinimize]), up enters fullscreen; in fullscreen down exits it.
 */
@OptIn(UnstableApi::class)
@Composable
fun VideoPlayerScreen(
    item: LibraryItem,
    onAudioOnly: () -> Unit,
    onClose: () -> Unit,
    canMinimize: Boolean,
    /** "Open with…" another app; null when the file can't be shared out. */
    onOpenWith: (() -> Unit)? = null,
    /** Leaves after a swipe down threw the screen off the bottom (the nav pop can be quick: nothing left to see). */
    onSwipedAway: () -> Unit = onClose,
) {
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

    // The screen's mode: ONE state, changed only by [reduce] via [dispatch] (see PlayerScreenState.kt).
    var screenState by remember {
        mutableStateOf(PlayerScreenState(inPip = activity?.isInPictureInPictureMode == true))
    }
    val sideways = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    // 9:16 / square: the player stays portrait (⛶ only hides the bars); dispose restores UNSPECIFIED.
    val vertical = isVerticalVideo(video.width, video.height)
    // Everything but the layout's landscape, which BoxWithConstraints below fills in each composition.
    val baseCtx = PlayerContext(
        canMinimize = canMinimize,
        vertical = vertical,
        sideways = sideways,
        isPlaying = isPlaying && !video.ended,
        audioOnly = video.audioOnly,
    )
    val ctxState = remember { mutableStateOf(baseCtx) }
    val onCloseNow by rememberUpdatedState(onClose)
    val onAudioOnlyNow by rememberUpdatedState(onAudioOnly)
    // Stable: reads the latest state, context and callbacks, so remembered gesture/lifecycle lambdas can call it.
    // A Minimize / Close effect goes to [leave] (the swipe defers it until its throw ends); the rest run at once.
    val dispatchLeaving: (PlayerEvent, (PlayerEffect) -> Unit) -> PlayerScreenState = remember(controller, autoPip, owner) {
        { event, leave ->
            val t = reduce(screenState, event, ctxState.value)
            screenState = t.state
            t.effects.forEach { effect ->
                when (effect) {
                    PlayerEffect.Minimize, PlayerEffect.Close -> leave(effect)
                    PlayerEffect.HandOffToAudio -> onAudioOnlyNow()
                    PlayerEffect.Pause -> controller.pause()
                    is PlayerEffect.AutoPipEligible -> autoPip.update(effect.eligible, autoPip.aspect, owner)
                }
            }
            t.state
        }
    }
    val dispatch: (PlayerEvent) -> PlayerScreenState = remember(dispatchLeaving) {
        { event -> dispatchLeaving(event) { onCloseNow() } }
    }
    val dispatchLeavingNow by rememberUpdatedState(dispatchLeaving)
    val onSwipedAwayNow by rememberUpdatedState(onSwipedAway)
    // Remembered gesture lambdas and long-lived listeners always call the current dispatch.
    val dispatchNow by rememberUpdatedState(dispatch)
    // Touch-and-hold on a side: 2x while held (PlayerController puts the previous speed back).
    var boosting by remember { mutableStateOf(false) }
    // A hold that started paused only plays while the finger is down: it isn't "playing" for auto-PiP.
    var boostFromPaused by remember { mutableStateOf(false) }
    val endHold = {
        boosting = false
        boostFromPaused = false
        controller.endSpeedBoost()
    }
    val endHoldNow by rememberUpdatedState(endHold)
    val pipEligible = autoPipEligible(screenState, baseCtx) && !(boosting && boostFromPaused)
    LaunchedEffect(pipEligible, autoPipAspect) {
        autoPip.update(pipEligible, autoPipAspect, owner)
    }
    val inPip = screenState.inPip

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
    // Pinch zoom: for this video only (a new item, or reopening the player, starts at Fit); not saved.
    var zoom by remember(item.id) { mutableStateOf(VideoZoom.Fit) }
    var zoomLabelShown by remember { mutableStateOf(false) }
    var zoomLabelKey by remember { mutableIntStateOf(0) }
    fun zoomTo(next: VideoZoom) {
        if (next == zoom) return
        zoom = next
        zoomLabelShown = true
        zoomLabelKey++
    }
    LaunchedEffect(zoomLabelKey) {
        if (zoomLabelShown) {
            delay(ZOOM_LABEL_MS)
            zoomLabelShown = false
        }
    }
    val reducedMotion = LocalReducedMotion.current

    // Back: leaves fullscreen (⛶ or rotated) when not in PiP; otherwise minimizes when it can, else closes.
    BackHandler { dispatch(PlayerEvent.Back) }
    // Leaving the player by any path restores the orientation and the system bars (owner effect above).
    // While portrait is forced, watch the sensor; once the phone is upright, hand rotation back to the system.
    val holdPortrait = holdsPortrait(screenState)
    DisposableEffect(activity, holdPortrait) {
        if (activity == null || !holdPortrait) return@DisposableEffect onDispose {}
        val listener = object : OrientationEventListener(activity) {
            override fun onOrientationChanged(degrees: Int) {
                if (isUprightPortrait(degrees)) dispatchNow(PlayerEvent.DeviceUpright)
            }
        }
        // No sensor: portrait stays forced until the screen is left (onDispose above restores UNSPECIFIED).
        if (listener.canDetectOrientation()) listener.enable()
        onDispose { listener.disable() }
    }

    // PiP: controls hidden. Leaving the app (not into PiP), or dismissing the PiP window, pauses (unless handed off).
    // The activity's lifecycle, not the nav entry's: popping the entry on "Audio" must not count as leaving the app.
    DisposableEffect(activity, lifecycleOwner) {
        val appLifecycle = (activity ?: lifecycleOwner).lifecycle
        val pipListener = Consumer<PictureInPictureModeChangedInfo> { info ->
            val started = appLifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
            dispatchNow(PlayerEvent.PipChanged(info.isInPictureInPictureMode, appStarted = started))
        }
        activity?.addOnPictureInPictureModeChangedListener(pipListener)
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                // Leaving mid-hold: speed and pause come back first, so the stop sees the real state.
                endHoldNow()
                dispatchNow(PlayerEvent.AppStopped(inPip = activity?.isInPictureInPictureMode == true))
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
        onDispose { if (pausesOnDispose(screenState)) controller.pause() }
    }

    // Vertical swipes (YouTube-style): normal → down minimizes, up enters fullscreen; fullscreen → down exits.
    // The content follows the finger; the gesture reads current state through these stable lambdas.
    val swipeOffset = remember { Animatable(0f) }
    val swipeScope = rememberCoroutineScope()
    val infoScroll = rememberScrollState()
    var stageBottomPx by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    val canMinimizeNow by rememberUpdatedState(canMinimize)

    val playPause = {
        if (video.ended) controller.seekTo(0)
        controller.togglePlayPause()
        interacted()
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
        val ctx = baseCtx.copy(landscape = maxWidth > maxHeight)
        // Published after the composition is applied, not written during (sub)composition.
        SideEffect { ctxState.value = ctx }
        val fullscreen = fullscreenUi(screenState, ctx)
        // The mode the window follows (also while the exit animation runs) plus the inputs it depends on.
        val orientation = orientationFor(screenState, ctx)
        val hideBars = barsHidden(screenState, ctx)
        LaunchedEffect(activity, orientation, hideBars) {
            val a = activity ?: return@LaunchedEffect
            // A screen fading out (another video screen took over) leaves the window alone.
            if (!autoPip.isOwner(owner)) return@LaunchedEffect
            a.requestedOrientation = orientation
            // Rotated to landscape without ⛶: no orientation lock, but the bars still hide.
            a.setSystemBarsHidden(hideBars)
        }
        val heightNow by rememberUpdatedState(constraints.maxHeight)
        val canClaimSwipe = remember {
            { down: Offset, downward: Boolean ->
                val state = screenState
                val c = ctxState.value
                // A hold for 2x keeps the finger: drifting while held never turns into a swipe.
                if (boosting || !swipeClaimable(state, c, downward)) {
                    false
                } else if (fullscreenUi(state, c)) {
                    // Edges are left to the transient system bars.
                    val edge = with(density) { SWIPE_EDGE_DP.dp.toPx() }
                    down.y > edge && down.y < heightNow - edge
                } else {
                    // Stage / controls: anything claimable. Info area: only down while scrolled to the top.
                    down.y < stageBottomPx || (downward && canMinimizeNow && infoScroll.value == 0)
                }
            }
        }
        val onSwipeRelease = remember {
            { drag: Float, velocity: Float, height: Float ->
                val event = when (swipeGesture(drag, height, velocity, density.density)) {
                    SwipeGesture.Down -> PlayerEvent.SwipeDown
                    SwipeGesture.Up -> PlayerEvent.SwipeUp
                    SwipeGesture.None -> null
                }
                if (event == null) {
                    null
                } else {
                    // Leave only if this release started the exit (after the throw); otherwise spring back.
                    // The state is Leaving from now on, so gestures, ⌄, Back and auto-PiP are off during the throw.
                    var leave: (() -> Unit)? = null
                    val before = screenState.mode
                    val after = dispatchLeavingNow(event) { effect ->
                        leave = if (effect == PlayerEffect.Minimize) ({ onSwipedAwayNow() }) else ({ onCloseNow() })
                    }
                    if (before !is PlayerMode.Leaving && after.mode is PlayerMode.Leaving) {
                        leave ?: { onCloseNow() }
                    } else {
                        null
                    }
                }
            }
        }
        if (!fullscreen && canMinimize) {
            // As a swipe down carries the screen away, the black backdrop it reveals fades to the app background,
            // so the throw ends there (no dark flash before the tabs in the light theme). Drawn only, no recomposition.
            Box(
                Modifier.matchParentSize().drawBehind {
                    val gone = (swipeOffset.value / size.height).coerceIn(0f, 1f)
                    if (gone > 0f) drawRect(colors.bg, alpha = gone)
                },
            )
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
            // Zoom applies where the stage is the whole screen (fullscreen, landscape, the vertical player's ⛶);
            // the portrait stage stays Fit, and the zoom comes back on re-entering fullscreen.
            val zoomable = fullscreen && !inPip
            val shownZoom = if (zoomable) zoom else VideoZoom.Fit
            Box(stageModifier.clipToBounds(), contentAlignment = Alignment.Center) {
                val aspect = if (video.width > 0 && video.height > 0) video.width.toFloat() / video.height else 16f / 9f
                Box(Modifier.videoFrame(aspect, shownZoom).testTag(VIDEO_FRAME_TAG)) {
                    AndroidView(
                        factory = { ctx -> SurfaceView(ctx).also(controller::attachVideoSurface) },
                        modifier = Modifier.fillMaxSize(),
                        update = { it.keepScreenOn = isPlaying },
                        // The controller holds the view until detached; a newer view may already own the player.
                        onRelease = controller::detachVideoSurface,
                    )
                }
                // Subtitles keep to the fitted picture, so a filled (cropped) one never pushes them off screen.
                Box(Modifier.videoFrame(aspect, VideoZoom.Fit)) {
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
                    // One detector for tap / double tap / hold / pinch (PlayerGestures.kt), so they never fight; the
                    // swipes above it (verticalSwipes) leave two-finger touches and holds alone.
                    val zoomableNow by rememberUpdatedState(zoomable)
                    Box(
                        Modifier.matchParentSize()
                            .semantics {
                                if (zoomable) {
                                    // TalkBack: pinch has a custom action.
                                    contentDescription = "Video"
                                    val label = if (zoom == VideoZoom.Fill) "Original size" else "Zoom to fill"
                                    customActions = listOf(
                                        CustomAccessibilityAction(label) {
                                            zoomTo(if (zoom == VideoZoom.Fill) VideoZoom.Fit else VideoZoom.Fill)
                                            true
                                        },
                                    )
                                }
                            }
                            // Keyed by item: a queue moving on restarts the detector (a hold in progress ends
                            // through its finally) with this item's zoom state.
                            .pointerInput(item.id) {
                                detectStageGestures(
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
                                    // Left / right third (physical sides, also in RTL); the middle holds as before.
                                    onHoldStart = { zone ->
                                        if (zone == HoldZone.Middle || video.ended || nowPlaying?.item?.id != item.id) {
                                            false
                                        } else {
                                            boosting = true
                                            boostFromPaused = nowPlaying?.isPlaying != true
                                            controller.startSpeedBoost()
                                            true
                                        }
                                    },
                                    onHoldEnd = { endHoldNow() },
                                    pinchEnabled = { zoomableNow },
                                    onPinch = { scale -> zoomTo(zoomAfterPinch(zoom, scale)) },
                                )
                            },
                    )
                    Fade(visible = controlsVisible, modifier = Modifier.matchParentSize()) {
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
                                dispatch(PlayerEvent.ToggleFullscreen)
                                interacted()
                            },
                            onScrub = { scrub = it },
                            onScrubEnd = { fraction ->
                                if (fraction != null && durationMs > 0) controller.seekTo((fraction * durationMs).toLong())
                                scrub = null
                                interacted()
                            },
                            onLeave = {
                                dispatch(if (canMinimize) PlayerEvent.MinimizeButton else PlayerEvent.CloseButton)
                            },
                            minimizes = canMinimize,
                        )
                    }
                    SeekHints(hint)
                    SpeedBoostPill(visible = boosting, reduced = reducedMotion)
                    ZoomLabel(visible = zoomLabelShown, text = zoomLabel(zoom), reduced = reducedMotion)
                }
                if (video.isBuffering) CircularProgressIndicator(color = Color.White, modifier = Modifier.size(40.dp))
                video.playbackError?.takeIf { current != null }?.let { PlaybackIssueOverlay(it, onOpenWith, onClose) }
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
                    onAudio = { dispatch(PlayerEvent.AudioTile) },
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

/** Over the black stage: why the video won't play, and a way out to another app. */
@Composable
private fun BoxScope.PlaybackIssueOverlay(issue: PlaybackIssue, onOpenWith: (() -> Unit)?, onClose: () -> Unit) {
    Column(
        Modifier.matchParentSize().background(Color.Black).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(issue.message, style = UnchukoTheme.type.headline, color = Color.White, textAlign = TextAlign.Center)
        if (onOpenWith != null) UButton(text = "Open with…", onClick = onOpenWith)
        // The overlay covers the stage controls (⌄/✕), so it carries its own way out.
        UButton(text = "Close", onClick = onClose, style = UButtonStyle.Plain)
    }
}
