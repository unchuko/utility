package app.unchuko.design.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.runtime.derivedStateOf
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
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import app.unchuko.design.UnchukoTheme
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** Test tags for [CollapsingLargeTitleScaffold]. */
object CollapsingTitleTags {
    const val SmallTitle = "collapsing_small_title"
    const val BigTitle = "collapsing_big_title"
}

/**
 * Requests to scroll the nearest [CollapsingLargeTitleScaffold] back to the top (re-tapping the selected tab).
 * The shell provides one flow per tab page; the default never emits.
 */
val LocalScrollToTopRequests = compositionLocalOf<Flow<Unit>> { emptyFlow() }

/** Small bar title stays on until this much of the big title is visible again (anti-flicker). */
private val SmallTitleShowBack = 8.dp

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
 * shows once content is under the header, then [content].
 *
 * [content] must contain one vertically scrolling container driven by [scrollState] (a [LazyListState],
 * [LazyGridState] or [ScrollState]). The big title hides before the list scrolls and comes back once the list
 * is at its top; a partly hidden title snaps to shown or hidden when scrolling stops. The small centered bar
 * title fades in only when the big title is fully hidden. A list that can't scroll keeps its big title.
 */
@Composable
fun CollapsingLargeTitleScaffold(
    title: String,
    scrollState: ScrollableState,
    modifier: Modifier = Modifier,
    state: CollapsingTitleState = rememberCollapsingTitleState(),
    trailing: @Composable () -> Unit = {},
    pinned: (@Composable ColumnScope.() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val colors = UnchukoTheme.colors
    val density = LocalDensity.current
    state.showBackPx = with(density) { SmallTitleShowBack.toPx() }
    val scope = rememberCoroutineScope()
    val snap = remember { SnapRunner() }

    val connection = remember(state, scrollState) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput) snap.cancel()
                if (available.y >= 0f) return Offset.Zero
                val r = offerTitleScroll(
                    state.hiddenPx, state.titleHeightPx, available.y,
                    canCollapse = scrollState.canScrollForward, isLeftover = false,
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
                snap.launch(scope) { settle(state) }
                return Velocity.Zero
            }
        }
    }

    // Content that fits without scrolling shows its big title (e.g. a filter left only a few rows).
    LaunchedEffect(state, scrollState) {
        snapshotFlow {
            state.hiddenPx > 0f && !scrollState.isScrollInProgress &&
                !scrollState.canScrollForward && !scrollState.canScrollBackward
        }.filter { it }.collect { snap.launch(scope) { animateHidden(state, 0f) } }
    }

    val requests = LocalScrollToTopRequests.current
    LaunchedEffect(requests, state, scrollState) {
        requests.collect {
            snap.launch(scope) {
                scrollState.scrollToTop()
                animateHidden(state, 0f)
            }
        }
    }

    val showDivider by remember(state, scrollState) {
        derivedStateOf { state.smallTitleVisible || scrollState.canScrollBackward }
    }

    Column(modifier.fillMaxSize().background(colors.bg).windowInsetsPadding(WindowInsets.statusBars)) {
        // Thin bar: small centered title (only when the big one is fully hidden) and the trailing action.
        Box(Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(horizontal = 16.dp)) {
            SmallTitle(title, state.smallTitleVisible, Modifier.align(Alignment.Center).padding(horizontal = 56.dp))
            Box(Modifier.align(Alignment.CenterEnd)) { trailing() }
        }
        // Big title: reports a height reduced by the hidden part and draws shifted up, clipped at the bar.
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
            Text(
                title,
                style = UnchukoTheme.type.largeTitle,
                color = colors.label,
                modifier = Modifier
                    .fillMaxWidth()
                    .onSizeChanged { state.updateTitleHeight(it.height.toFloat()) }
                    .padding(start = 16.dp, end = 16.dp, bottom = 8.dp)
                    .semantics { heading() }
                    .testTag(CollapsingTitleTags.BigTitle),
            )
        }
        if (pinned != null) {
            Column(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                content = pinned,
            )
        }
        // Always 0.5dp tall so the list never jumps; only its colour toggles (draw phase only).
        Box(
            Modifier
                .fillMaxWidth()
                .height(0.5.dp)
                .drawBehind { if (showDivider) drawRect(colors.separator) },
        )
        Box(Modifier.fillMaxWidth().weight(1f).nestedScroll(connection)) { content() }
    }
}

/** Binary on/off with a short fade; not tied to the scroll fraction. */
@Composable
private fun SmallTitle(title: String, visible: Boolean, modifier: Modifier) {
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = fadeIn(tween(SMALL_TITLE_FADE_MS)),
        exit = fadeOut(tween(SMALL_TITLE_FADE_MS)),
    ) {
        Text(
            title,
            style = UnchukoTheme.type.headline,
            color = UnchukoTheme.colors.label,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.testTag(CollapsingTitleTags.SmallTitle),
        )
    }
}

internal const val SMALL_TITLE_FADE_MS = 150
private const val SNAP_MS = 220

/** One title animation at a time; a new drag or request cancels the running one. */
private class SnapRunner {
    private var job: Job? = null
    fun cancel() {
        job?.cancel()
        job = null
    }

    fun launch(scope: kotlinx.coroutines.CoroutineScope, block: suspend () -> Unit) {
        cancel()
        job = scope.launch { block() }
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
