package app.unchuko.design.components

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.unchuko.design.Radius
import app.unchuko.design.UnchukoTheme
import app.unchuko.design.motion.LocalReducedMotion
import app.unchuko.design.motion.isReducedMotion
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/** One tip: the element registered with [spotlightTarget] under [targetId], and the bubble [text]. */
data class SpotlightStep(val targetId: String, val text: String)

/**
 * Progress through a list of [SpotlightStep]s. Create with [rememberSpotlightState] so the current step
 * survives configuration changes and process death.
 */
@Stable
class SpotlightState internal constructor(
    val steps: List<SpotlightStep>,
    initialIndex: Int = 0,
    initialSkipped: Boolean = false,
    initialReported: Boolean = false,
) {
    internal var index by mutableIntStateOf(initialIndex.coerceIn(0, steps.size))
        private set

    /** True once the user pressed Skip (or Back). */
    var skipped by mutableStateOf(initialSkipped)
        private set

    /** Whether the host already called onFinished, so a restored finished state doesn't report twice. */
    internal var reported by mutableStateOf(initialReported)

    /** The step being shown, or null when finished. */
    val current: SpotlightStep? get() = steps.getOrNull(index)

    val finished: Boolean get() = index >= steps.size

    /** Next step; on the last step this finishes (not skipped). */
    fun next() {
        if (!finished) index++
    }

    /** Ends the tour at once, marked as skipped. */
    fun skip() {
        if (finished) return
        skipped = true
        index = steps.size
    }

    /** Moves past a step whose target isn't laid out; doesn't count as a user skip. */
    internal fun passMissing() = next()

    internal companion object {
        fun saver(steps: List<SpotlightStep>): Saver<SpotlightState, List<Any>> = Saver(
            save = { listOf(it.index, it.skipped, it.reported) },
            restore = {
                SpotlightState(steps, it[0] as Int, it[1] as Boolean, it[2] as Boolean)
            },
        )
    }
}

@Composable
fun rememberSpotlightState(steps: List<SpotlightStep>): SpotlightState =
    rememberSaveable(steps, saver = SpotlightState.saver(steps)) { SpotlightState(steps) }

/** Bounds (root coordinates) of every element tagged with [spotlightTarget] under the nearest [SpotlightHost]. */
@Stable
class SpotlightRegistry {
    private val bounds = mutableStateMapOf<String, Rect>()

    /** Bounds in root coordinates, or null if the target isn't laid out or has no visible area. */
    fun boundsOf(id: String): Rect? = bounds[id]?.takeIf { it.width > 0f && it.height > 0f }

    internal fun update(id: String, rect: Rect) {
        if (bounds[id] != rect) bounds[id] = rect
    }

    internal fun remove(id: String) {
        bounds.remove(id)
    }
}

val LocalSpotlightRegistry = staticCompositionLocalOf<SpotlightRegistry?> { null }

/** Registers this element's bounds (root coordinates, clipped to what's visible) as spotlight target [id]. */
fun Modifier.spotlightTarget(id: String): Modifier = this then SpotlightTargetElement(id)

private data class SpotlightTargetElement(val id: String) : ModifierNodeElement<SpotlightTargetNode>() {
    override fun create() = SpotlightTargetNode(id)
    override fun update(node: SpotlightTargetNode) {
        if (node.id != id) {
            node.registered?.remove(node.id)
            node.id = id
        }
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "spotlightTarget"
        properties["id"] = id
    }
}

private class SpotlightTargetNode(var id: String) :
    Modifier.Node(), GlobalPositionAwareModifierNode, CompositionLocalConsumerModifierNode {
    var registered: SpotlightRegistry? = null

    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        val registry = currentValueOf(LocalSpotlightRegistry) ?: return
        registered = registry
        registry.update(id, coordinates.boundsInRoot())
    }

    override fun onDetach() {
        registered?.remove(id)
        registered = null
    }
}

private val ScrimColor = Color.Black.copy(alpha = 0.6f)
private val CutoutPadding = 8.dp
private val CutoutRadius = 16.dp
private val BubbleGap = 12.dp
private val EdgeMargin = 16.dp
private val BubbleMaxWidth = 360.dp
private const val ENTER_MILLIS = 200
private const val MISSING_GRACE_MILLIS = 600L

/** Enter duration: 0 (instant) when the system "Remove animations" setting is on. */
internal fun spotlightAnimationMillis(context: Context): Int =
    spotlightAnimationMillis(isReducedMotion(context.contentResolver))

internal fun spotlightAnimationMillis(reduced: Boolean): Int = if (reduced) 0 else ENTER_MILLIS

/**
 * Bubble top-left in container pixels: below [cutout] if it fits above the bottom margin, else above it;
 * horizontally centred on the cut-out; always clamped inside the container with [marginPx].
 */
internal fun spotlightBubbleOffset(
    cutout: Rect,
    bubble: IntSize,
    container: IntSize,
    gapPx: Int,
    marginPx: Int,
): IntOffset {
    val maxX = (container.width - marginPx - bubble.width).coerceAtLeast(marginPx)
    val maxY = (container.height - marginPx - bubble.height).coerceAtLeast(marginPx)
    val x = (cutout.center.x - bubble.width / 2f).roundToInt().coerceIn(marginPx, maxX)
    val below = cutout.bottom.roundToInt() + gapPx
    val y = if (below + bubble.height <= container.height - marginPx) {
        below
    } else {
        cutout.top.roundToInt() - gapPx - bubble.height
    }
    return IntOffset(x, y.coerceIn(marginPx, maxY))
}

/**
 * Provides [LocalSpotlightRegistry] to [content] and, while [state] has a current step, draws a dim scrim
 * with a rounded cut-out around that step's target plus a tip bubble (Next/Done, Skip). Scrim taps do
 * nothing; Back = Skip. Steps whose target has no bounds are passed over. [onFinished] gets `true` if skipped.
 */
@Composable
fun SpotlightHost(
    state: SpotlightState?,
    onFinished: (skipped: Boolean) -> Unit,
    content: @Composable () -> Unit,
) {
    val registry = remember { SpotlightRegistry() }
    Box {
        CompositionLocalProvider(LocalSpotlightRegistry provides registry) { content() }
        if (state != null) {
            LaunchedEffect(state, state.finished) {
                if (state.finished && !state.reported) {
                    state.reported = true
                    onFinished(state.skipped)
                }
            }
            val step = state.current
            if (step != null) {
                SpotlightOverlay(state, step, registry, Modifier.matchParentSize())
            }
        }
    }
}

@Composable
private fun SpotlightOverlay(
    state: SpotlightState,
    step: SpotlightStep,
    registry: SpotlightRegistry,
    modifier: Modifier,
) {
    BackHandler { state.skip() }

    val index = state.index
    val targetInRoot = registry.boundsOf(step.targetId)
    // Whether this step's target has been laid out at least once (reset per step).
    var seen by remember(index) { mutableStateOf(false) }
    if (targetInRoot != null) seen = true
    LaunchedEffect(index, targetInRoot == null) {
        if (targetInRoot == null) {
            // Never laid out: give it one frame. Laid out before (layout change, keyboard, transition): a grace
            // period, so a target that briefly loses its bounds isn't passed over.
            if (seen) delay(MISSING_GRACE_MILLIS) else withFrameNanos { }
            if (registry.boundsOf(step.targetId) == null && state.index == index) state.passMissing()
        }
    }

    var origin by remember { mutableStateOf<Offset?>(null) }
    val density = LocalDensity.current
    val padPx = with(density) { CutoutPadding.toPx() }
    val hostOrigin = origin
    val cutout = if (targetInRoot != null && hostOrigin != null) {
        targetInRoot.translate(-hostOrigin).inflate(padPx)
    } else {
        null
    }

    val millis = spotlightAnimationMillis(LocalReducedMotion.current)
    val enter = remember { Animatable(if (millis == 0) 1f else 0f) }
    LaunchedEffect(index, millis) {
        if (millis == 0) {
            enter.snapTo(1f)
        } else {
            enter.snapTo(0f)
            enter.animateTo(1f, tween(millis))
        }
    }

    Box(modifier.onGloballyPositioned { origin = it.positionInRoot() }) {
        val radiusPx = with(density) { CutoutRadius.toPx() }
        Box(
            Modifier
                .fillMaxSize()
                .clearAndSetSemantics { }
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) awaitPointerEvent().changes.forEach { it.consume() }
                    }
                }
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .drawWithContent {
                    drawRect(ScrimColor)
                    if (cutout != null) {
                        drawRoundRect(
                            color = Color.Black,
                            topLeft = cutout.topLeft,
                            size = cutout.size,
                            cornerRadius = CornerRadius(radiusPx),
                            blendMode = BlendMode.Clear,
                        )
                    }
                }
        )
        if (cutout != null) {
            // Marker for the cut-out area (tests); no semantics beyond the tag, no input.
            with(density) {
                Spacer(
                    Modifier
                        .offset { IntOffset(cutout.left.roundToInt(), cutout.top.roundToInt()) }
                        .size(cutout.width.toDp(), cutout.height.toDp())
                        .testTag("spotlight_cutout")
                )
            }
            SpotlightBubble(
                cutout = cutout,
                progress = { enter.value },
                text = step.text,
                isLast = index == state.steps.lastIndex,
                onNext = state::next,
                onSkip = state::skip,
            )
        }
    }
}

@Composable
private fun SpotlightBubble(
    cutout: Rect,
    progress: () -> Float,
    text: String,
    isLast: Boolean,
    onNext: () -> Unit,
    onSkip: () -> Unit,
) {
    val colors = UnchukoTheme.colors
    val shape = RoundedCornerShape(Radius.lg)
    Layout(
        content = {
            Column(
                Modifier
                    .testTag("spotlight_bubble")
                    .semantics { liveRegion = LiveRegionMode.Polite }
                    .graphicsLayer {
                        val p = progress()
                        alpha = p
                        val s = 0.96f + 0.04f * p
                        scaleX = s
                        scaleY = s
                    }
                    .background(colors.surface, shape)
                    .border(1.dp, colors.separator, shape)
                    .padding(16.dp)
            ) {
                Text(text = text, style = UnchukoTheme.type.body, color = colors.label)
                Spacer(Modifier.size(12.dp))
                Row(
                    Modifier.align(androidx.compose.ui.Alignment.End),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    UButton(text = "Skip", onClick = onSkip, style = UButtonStyle.Plain)
                    UButton(text = if (isLast) "Done" else "Next", onClick = onNext)
                }
            }
        },
        modifier = Modifier.fillMaxSize(),
    ) { measurables, constraints ->
        val margin = EdgeMargin.roundToPx()
        val maxWidth = (constraints.maxWidth - 2 * margin)
            .coerceAtMost(BubbleMaxWidth.roundToPx())
            .coerceAtLeast(0)
        val placeable = measurables.first().measure(
            Constraints(maxWidth = maxWidth, maxHeight = constraints.maxHeight)
        )
        layout(constraints.maxWidth, constraints.maxHeight) {
            val pos = spotlightBubbleOffset(
                cutout = cutout,
                bubble = IntSize(placeable.width, placeable.height),
                container = IntSize(constraints.maxWidth, constraints.maxHeight),
                gapPx = BubbleGap.roundToPx(),
                marginPx = margin,
            )
            // Absolute position: placement is computed from root coordinates, so don't mirror in RTL.
            placeable.place(pos)
        }
    }
}
