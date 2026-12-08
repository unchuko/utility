package app.unchuko.design.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import app.unchuko.design.UnchukoTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** Test tags for [CollapsingLargeTitleScaffold]. */
object CollapsingTitleTags {
    const val SmallTitle = "collapsing_small_title"
    const val BigTitle = "collapsing_big_title"
    const val Pinned = "collapsing_pinned"
}

/**
 * Requests to scroll the nearest [CollapsingLargeTitleScaffold] back to the top (re-tapping the selected tab).
 * The shell provides one flow per tab page; the default never emits.
 */
val LocalScrollToTopRequests = compositionLocalOf<Flow<Unit>> { emptyFlow() }

/** Small bar title stays on until this much of the big title is visible again (anti-flicker). */
private val SmallTitleShowBack = 8.dp

/** Minimum bar height; the bar grows with large fonts instead of clipping. */
private val BarMinHeight = 44.dp

/** Gap between the small title and the space kept for the trailing control. */
private val BarGap = 8.dp

/**
 * How much of the big title is scrolled away, and whether the small bar title shows. Saveable, so a tab keeps
 * its collapsed state when its pager page is disposed and recreated.
 */
@Stable
class CollapsingTitleState internal constructor(hiddenPx: Float, titleHeightPx: Float, smallTitleVisible: Boolean) {
    /** Pixels of the big title scrolled out of view (0 = fully shown, [titleHeightPx] = fully hidden). */
    var hiddenPx by mutableFloatStateOf(hiddenPx)
        private set

    /** Measured height of the big title block, 0 until measured. */
    var titleHeightPx by mutableFloatStateOf(titleHeightPx)
        private set

    /** Binary small-title switch, with hysteresis ([nextSmallTitleVisible]). */
    var smallTitleVisible by mutableStateOf(smallTitleVisible)
        private set

    internal var showBackPx = 0f

    internal val isFullyHidden: Boolean get() = titleHeightPx > 0f && hiddenPx >= titleHeightPx - HIDDEN_EPSILON_PX

    internal fun updateHidden(px: Float) {
        hiddenPx = px.coerceIn(0f, titleHeightPx.coerceAtLeast(0f))
        refresh()
    }

    /** A new title height (font scale, rotation) keeps a fully hidden title fully hidden. */
    internal fun updateTitleHeight(px: Float) {
        if (px == titleHeightPx) return
        val wasHidden = isFullyHidden
        titleHeightPx = px
        hiddenPx = if (wasHidden) px else hiddenPx.coerceIn(0f, px)
        refresh()
    }

    private fun refresh() {
        smallTitleVisible = nextSmallTitleVisible(smallTitleVisible, hiddenPx, titleHeightPx, showBackPx)
    }

    companion object {
        val Saver = listSaver<CollapsingTitleState, Any>(
            save = { listOf(it.hiddenPx, it.titleHeightPx, it.smallTitleVisible) },
            restore = { CollapsingTitleState(it[0] as Float, it[1] as Float, it[2] as Boolean) },
        )
    }
}

@Composable
fun rememberCollapsingTitleState(): CollapsingTitleState =
    rememberSaveable(saver = CollapsingTitleState.Saver) { CollapsingTitleState(0f, 0f, false) }

/**
 * iOS-style tab screen header. A thin top bar (with [trailing] at its end) sits under the status bar; below it
 * the big [title] scrolls away with the content, then [pinned] controls that never scroll, then a hairline that
 * shows once content has scrolled under the header, then [content].
 *
 * [content] must contain one vertically scrolling container driven by [scrollState] (a [LazyListState],
 * [LazyGridState] or [ScrollState]). The big title hides before the list scrolls and comes back once the list
 * is at its top; a partly hidden title snaps to shown or hidden when scrolling stops. The small centered bar
 * title fades in only when the big title is fully hidden. Content that fits with the title shown keeps it.
 * Dragging on the header scrolls like dragging the list, through the same nested-scroll chain (so a parent
 * pull-to-refresh sees a pull on the header). Set [topBarCovered] while an overlay hides the top bar, so
 * TalkBack doesn't reach the bar (and its heading) underneath.
 */
@Composable
fun CollapsingLargeTitleScaffold(
    title: String,
    scrollState: ScrollableState,
    modifier: Modifier = Modifier,
    state: CollapsingTitleState = rememberCollapsingTitleState(),
    trailing: @Composable () -> Unit = {},
    pinned: (@Composable ColumnScope.() -> Unit)? = null,
    /** True while another bar (e.g. a selection bar) is laid over the top bar: its semantics are cleared. */
    topBarCovered: Boolean = false,
    content: @Composable () -> Unit,
) {
    val colors = UnchukoTheme.colors
    val density = LocalDensity.current
    state.showBackPx = with(density) { SmallTitleShowBack.toPx() }
    val scope = rememberCoroutineScope()
    val runner = remember { TitleAnimator() }

    val connection = remember(state, scrollState) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput) runner.cancel()
                if (available.y >= 0f) return Offset.Zero
                val r = offerTitleScroll(
                    state.hiddenPx, state.titleHeightPx, available.y,
                    canCollapse = canCollapseTitle(state.hiddenPx, scrollState.canScrollForward),
                    isLeftover = false,
                )
                state.updateHidden(r.hiddenPx)
                return Offset(0f, r.consumedPx)
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (available.y <= 0f) return Offset.Zero
                val r = offerTitleScroll(
                    state.hiddenPx, state.titleHeightPx, available.y,
                    canCollapse = false, isLeftover = true,
                )
                state.updateHidden(r.hiddenPx)
                return Offset(0f, r.consumedPx)
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                runner.launch(scope, TitleAnimator.SNAP) { settle(state) }
                return Velocity.Zero
            }
        }
    }

    // Content that shrank so it fits even with the title shown (e.g. a filter) shows the title again. Only for
    // lazy lists and grids, whose content size is known; a scrolling Column comes back on a pull down.
    LaunchedEffect(state, scrollState) {
        snapshotFlow {
            state.hiddenPx > 0f && !scrollState.isScrollInProgress && !scrollState.canScrollBackward &&
                contentFitsWithTitleShown(scrollState.contentEndPx(), scrollState.viewportEndPx(), state.hiddenPx)
        }.filter { it }.collect { runner.launch(scope, TitleAnimator.SNAP) { animateHidden(state, 0f) } }
    }

    // A new title height (font scale) while half hidden settles again.
    LaunchedEffect(state, scrollState) {
        snapshotFlow { state.titleHeightPx }.drop(1).collect {
            if (!scrollState.isScrollInProgress) runner.launch(scope, TitleAnimator.SNAP) { settle(state) }
        }
    }

    val requests = LocalScrollToTopRequests.current
    LaunchedEffect(requests, state, scrollState) {
        requests.collect {
            runner.launch(scope, TitleAnimator.TO_TOP) {
                coroutineScope {
                    launch { scrollState.scrollToTop() }
                    launch { animateHidden(state, 0f) }
                }
            }
        }
    }

    // The title connection wraps both the header and the content, so a drag on either runs the same nested-scroll
    // chain: parents (pull-to-refresh) see it, the title collapses first, then the list scrolls.
    Column(
        modifier
            .fillMaxSize()
            .background(colors.bg)
            .windowInsetsPadding(WindowInsets.statusBars)
            .nestedScroll(connection),
    ) {
        // Dragging the header or pinned area drives the list's own scroll state (as the list's own gesture does,
        // with the list's direction), so it flings, stops a running fling on touch and ends in onPostFling's
        // snap. Children (chips, the search field) keep taps and horizontal drags: this only takes over after
        // vertical touch slop.
        Column(
            Modifier.scrollable(
                state = scrollState,
                orientation = Orientation.Vertical,
                overscrollEffect = null,
                reverseDirection = true,
                // The header never scrolls the list to bring a focused pinned child (the search field) into
                // view: it shrinks as the title collapses, which would otherwise start a scroll that cancels
                // a running fling.
                bringIntoViewSpec = NoBringIntoView,
            ),
        ) {
            TopBar(title, state.smallTitleVisible, trailing, covered = topBarCovered)
            BigTitle(title, state)
            if (pinned != null) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .testTag(CollapsingTitleTags.Pinned)
                        .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    content = pinned,
                )
            }
        }
        // Always 0.5dp tall so the list never jumps; drawn only when content is under the header.
        Box(
            Modifier
                .fillMaxWidth()
                .height(0.5.dp)
                .drawBehind { if (scrollState.canScrollBackward) drawRect(colors.separator) },
        )
        Box(Modifier.fillMaxWidth().weight(1f)) { content() }
    }
}

/**
 * Bar with the small title centered and [trailing] at the end. The title keeps clear of the measured trailing
 * width on both sides, so it stays centered and never runs under the trailing control at large font scales.
 */
@Composable
private fun TopBar(title: String, smallTitleVisible: Boolean, trailing: @Composable () -> Unit, covered: Boolean) {
    Layout(
        content = {
            Box { trailing() }
            Box { SmallTitle(title, smallTitleVisible) } // a node even while hidden
        },
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .then(if (covered) Modifier.clearAndSetSemantics {} else Modifier),
    ) { measurables, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val trailingPlaceable = measurables[0].measure(loose)
        val titleMax = smallTitleMaxWidth(constraints.maxWidth, trailingPlaceable.width, BarGap.roundToPx())
        val titlePlaceable = measurables[1].measure(loose.copy(maxWidth = titleMax))
        val height = maxOf(BarMinHeight.roundToPx(), trailingPlaceable.height, titlePlaceable.height)
        layout(constraints.maxWidth, height) {
            trailingPlaceable.place(constraints.maxWidth - trailingPlaceable.width, (height - trailingPlaceable.height) / 2)
            titlePlaceable.place((constraints.maxWidth - titlePlaceable.width) / 2, (height - titlePlaceable.height) / 2)
        }
    }
}

/** Binary on/off with a short fade; not tied to the scroll fraction. Carries the heading while shown. */
@Composable
private fun SmallTitle(title: String, visible: Boolean) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(SMALL_TITLE_FADE_MS)),
        exit = fadeOut(tween(SMALL_TITLE_FADE_MS)),
    ) {
        Text(
            title,
            style = UnchukoTheme.type.headline,
            color = UnchukoTheme.colors.label,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.testTag(CollapsingTitleTags.SmallTitle).semantics { heading() },
        )
    }
}

/** Reports a height reduced by the hidden part and draws shifted up, clipped at the bar. */
@Composable
private fun BigTitle(title: String, state: CollapsingTitleState) {
    Box(
        Modifier
            .fillMaxWidth()
            .clipToBounds()
            .layout { measurable, constraints ->
                val p = measurable.measure(constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity))
                val hidden = state.hiddenPx.roundToInt().coerceIn(0, p.height)
                layout(p.width, p.height - hidden) { p.place(0, -hidden) }
            },
    ) {
        // While the small title is up it owns the heading, so TalkBack reads the title once.
        val a11y = if (state.smallTitleVisible) Modifier.clearAndSetSemantics {} else Modifier.semantics { heading() }
        Text(
            title,
            style = UnchukoTheme.type.largeTitle,
            color = UnchukoTheme.colors.label,
            modifier = Modifier
                .fillMaxWidth()
                .onSizeChanged { state.updateTitleHeight(it.height.toFloat()) }
                .padding(start = 16.dp, end = 16.dp, bottom = 8.dp)
                .testTag(CollapsingTitleTags.BigTitle)
                .then(a11y),
        )
    }
}

/** Never scrolls: the header's children are always in view. */
private object NoBringIntoView : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = 0f
}

internal const val SMALL_TITLE_FADE_MS = 150
private const val SNAP_MS = 220

/**
 * One title animation at a time. A user drag cancels any; a snap never replaces a running scroll-to-top
 * (a tab re-tap during a fling must win over that fling's end-of-scroll snap).
 */
private class TitleAnimator {
    private var job: Job? = null
    private var priority = 0

    fun cancel() {
        job?.cancel()
        job = null
    }

    fun launch(scope: CoroutineScope, priority: Int, block: suspend () -> Unit) {
        if (job?.isActive == true && this.priority > priority) return
        cancel()
        this.priority = priority
        job = scope.launch { block() }
    }

    companion object {
        const val SNAP = 1
        const val TO_TOP = 2
    }
}

private suspend fun settle(state: CollapsingTitleState) {
    val target = snapTarget(state.hiddenPx, state.titleHeightPx) ?: return
    animateHidden(state, target)
}

private suspend fun animateHidden(state: CollapsingTitleState, target: Float) {
    if (state.hiddenPx == target) return
    animate(state.hiddenPx, target, animationSpec = tween(SNAP_MS, easing = FastOutSlowInEasing)) { v, _ ->
        state.updateHidden(v)
    }
}

private suspend fun ScrollableState.scrollToTop() {
    when (this) {
        is LazyListState -> animateScrollToItem(0)
        is LazyGridState -> animateScrollToItem(0)
        is ScrollState -> animateScrollTo(0)
        else -> animateScrollBy(-Float.MAX_VALUE / 2)
    }
}

/** Bottom of the content in viewport pixels when it is all laid out, else null (unknown or not all visible). */
private fun ScrollableState.contentEndPx(): Float? = when (this) {
    is LazyListState -> layoutInfo.let { info ->
        val last = info.visibleItemsInfo.lastOrNull() ?: return null
        if (last.index != info.totalItemsCount - 1) return null
        (last.offset + last.size + info.afterContentPadding).toFloat()
    }
    is LazyGridState -> layoutInfo.let { info ->
        if (info.visibleItemsInfo.none { it.index == info.totalItemsCount - 1 }) return null
        (info.visibleItemsInfo.maxOf { it.offset.y + it.size.height } + info.afterContentPadding).toFloat()
    }
    else -> null
}

private fun ScrollableState.viewportEndPx(): Float = when (this) {
    is LazyListState -> layoutInfo.viewportEndOffset.toFloat()
    is LazyGridState -> layoutInfo.viewportEndOffset.toFloat()
    else -> 0f
}
