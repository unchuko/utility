package app.unchuko.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.unchuko.data.entities.LibraryItem
import app.unchuko.design.Radius
import app.unchuko.design.UIcons
import app.unchuko.design.UnchukoTheme
import app.unchuko.design.motion.UMotion
import app.unchuko.ui.formatDuration

// Controls, scrubber, seek hints and the info panel of the video screen ([VideoPlayerScreen]).

private val OverlayDim = Color(0x73000000) // rgba(0,0,0,0.45)

@Composable
internal fun VideoControls(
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
    onLeave: () -> Unit,
    minimizes: Boolean,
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
        // ⌄ minimize: back to the app with the video playing in the mini player. Where it can't show (Hidden
        // items), ✕ closes the player instead, so there is always an on-screen way out.
        Box(
            Modifier.align(Alignment.TopStart).padding(6.dp).size(44.dp).clip(CircleShape)
                .clickable(onClick = onLeave)
                .semantics { contentDescription = if (minimizes) "Minimize" else "Close" },
            contentAlignment = Alignment.Center,
        ) {
            Icon(if (minimizes) UIcons.ChevronDown else UIcons.Close, null, Modifier.size(26.dp), tint = Color.White)
        }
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
                            // Claimed by the parent swipe-down-to-minimize (consumed in its Initial pass): cancel the scrub.
                            if (change.isConsumed) break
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
internal fun SeekHints(hint: Int) {
    Row(Modifier.fillMaxSize()) {
        listOf(-1 to "−10 s", 1 to "+10 s").forEach { (direction, label) ->
            Box(Modifier.weight(1f).fillMaxSize(), contentAlignment = Alignment.Center) {
                Fade(visible = hint == direction) {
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

/** "2x ▸▸" near the top centre while a touch-and-hold plays fast. */
@Composable
internal fun SpeedBoostPill(visible: Boolean, reduced: Boolean) {
    Box(
        Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(top = 12.dp),
        contentAlignment = Alignment.TopCenter,
    ) {
        OverlayFade(visible, reduced) { OverlayPill("2x ▸▸") }
    }
}

/** "Zoomed to fill" / "Original", centred, briefly after a pinch. */
@Composable
internal fun ZoomLabel(visible: Boolean, text: String, reduced: Boolean) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        OverlayFade(visible, reduced) { OverlayPill(text) }
    }
}

/** [Fade], or no animation at all under reduced motion. */
@Composable
private fun OverlayFade(visible: Boolean, reduced: Boolean, content: @Composable () -> Unit) {
    if (reduced) {
        if (visible) content()
    } else {
        Fade(visible = visible, content = content)
    }
}

@Composable
private fun OverlayPill(text: String) {
    Text(
        text,
        style = UnchukoTheme.type.footnote.copy(fontWeight = FontWeight.SemiBold),
        color = Color.White,
        modifier = Modifier.clip(RoundedCornerShape(Radius.full)).background(OverlayDim)
            .padding(horizontal = 14.dp, vertical = 8.dp),
    )
}

@Composable
internal fun VideoInfo(
    item: LibraryItem,
    video: VideoState,
    onPip: () -> Unit,
    onSubtitles: () -> Unit,
    onSpeed: () -> Unit,
    onAudio: () -> Unit,
    scrollState: ScrollState,
    modifier: Modifier = Modifier,
) {
    val colors = UnchukoTheme.colors
    val type = UnchukoTheme.type
    Column(
        modifier
            .fillMaxWidth()
            .verticalScroll(scrollState)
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

/**
 * Fade in quickly, out more gently (on-screen overlays: controls, seek hints), without a layout scope
 * (AnimatedVisibility's Row/Column overloads would otherwise be picked).
 */
@Composable
internal fun Fade(visible: Boolean, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = fadeIn(UMotion.standardTween(UMotion.ShortMillis)),
        exit = fadeOut(UMotion.standardTween(UMotion.MediumMillis)),
    ) { content() }
}
