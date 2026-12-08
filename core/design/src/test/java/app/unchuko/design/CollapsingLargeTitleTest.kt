package app.unchuko.design

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import app.unchuko.design.components.CollapsingLargeTitleScaffold
import app.unchuko.design.components.CollapsingTitleState
import app.unchuko.design.components.CollapsingTitleTags
import app.unchuko.design.components.rememberCollapsingTitleState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class CollapsingLargeTitleTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var titleState: CollapsingTitleState

    private fun setScaffold(
        pinned: Boolean,
        scroll: @Composable () -> ScrollableState,
        content: @Composable (ScrollableState) -> Unit,
    ) {
        compose.setContent {
            UnchukoTheme {
                val s = scroll()
                titleState = rememberCollapsingTitleState()
                CollapsingLargeTitleScaffold(
                    title = "Library",
                    scrollState = s,
                    state = titleState,
                    pinned = if (pinned) ({ Text("Pinned tabs") }) else null,
                ) { content(s) }
            }
        }
    }

    private fun setList(rows: Int, pinned: Boolean = true): LazyListState {
        lateinit var list: LazyListState
        setScaffold(pinned, scroll = { rememberLazyListState().also { list = it } }) { s ->
            LazyColumn(Modifier.fillMaxSize().testTag("list"), state = s as LazyListState) {
                items(rows) { Text("Row $it", Modifier.height(60.dp)) }
            }
        }
        return list
    }

    /** Slow drag of [px] past touch slop (no real fling), on [tag]. */
    private fun dragUp(tag: String, px: Float) {
        compose.onNodeWithTag(tag).performTouchInput {
            val total = px + viewConfiguration.touchSlop
            val steps = 20
            down(center)
            repeat(steps) { moveBy(Offset(0f, -total / steps), delayMillis = 50) }
            advanceEventTime(300)
            up()
        }
        compose.waitForIdle()
    }

    @Test
    fun smallTitleAbsentAtTopAndShownAfterScrollingPastBigTitle() {
        setList(rows = 100)
        compose.onNodeWithTag(CollapsingTitleTags.SmallTitle).assertDoesNotExist()
        compose.onNodeWithTag(CollapsingTitleTags.BigTitle).assertIsDisplayed()

        compose.onNodeWithTag("list").performTouchInput { swipeUp() }
        compose.waitForIdle()

        compose.onNodeWithTag(CollapsingTitleTags.SmallTitle).assertIsDisplayed()
        compose.onNodeWithTag(CollapsingTitleTags.Pinned).assertIsDisplayed()
        // The hidden big title drops out of semantics, so the title is announced once.
        assertEquals(1, compose.onAllNodesWithText("Library").fetchSemanticsNodes().size)

        compose.onNodeWithTag("list").performTouchInput { swipeDown() }
        compose.onNodeWithTag("list").performTouchInput { swipeDown() }
        compose.waitForIdle()
        compose.onNodeWithTag(CollapsingTitleTags.SmallTitle).assertDoesNotExist()
        compose.onNodeWithTag(CollapsingTitleTags.BigTitle).assertIsDisplayed()
        assertEquals(1, compose.onAllNodesWithText("Library").fetchSemanticsNodes().size)
    }

    @Test
    fun shortListKeepsBigTitle() {
        val list = setList(rows = 2, pinned = false)
        compose.onNodeWithTag("list").performTouchInput { swipeUp() }
        compose.waitForIdle()
        compose.onNodeWithTag(CollapsingTitleTags.SmallTitle).assertDoesNotExist()
        compose.onNodeWithTag(CollapsingTitleTags.BigTitle).assertIsDisplayed()
        assertEquals(0, list.firstVisibleItemIndex)
    }

    @Test
    fun partialDragSnapsToNearestCleanState() {
        setList(rows = 100)
        val h = titleState.titleHeightPx
        assertTrue(h > 0f)

        dragUp("list", h * 0.25f)
        assertEquals(0f, titleState.hiddenPx)
        compose.onNodeWithTag(CollapsingTitleTags.SmallTitle).assertDoesNotExist()

        dragUp("list", h * 0.75f)
        assertEquals(h, titleState.hiddenPx)
        compose.onNodeWithTag(CollapsingTitleTags.SmallTitle).assertIsDisplayed()
    }

    @Test
    fun pinnedAreaKeepsItsSizeAndStaysPutOnceCollapsed() {
        setList(rows = 100)
        val start = compose.onNodeWithTag(CollapsingTitleTags.Pinned).getBoundsInRoot()
        compose.onNodeWithTag("list").performTouchInput { swipeUp() }
        compose.waitForIdle()
        val collapsed = compose.onNodeWithTag(CollapsingTitleTags.Pinned).getBoundsInRoot()
        compose.onNodeWithTag("list").performTouchInput { swipeUp() }
        compose.waitForIdle()
        val further = compose.onNodeWithTag(CollapsingTitleTags.Pinned).getBoundsInRoot()

        assertEquals(start.height, collapsed.height)
        assertEquals(start.width, collapsed.width)
        assertTrue(collapsed.top < start.top)
        assertEquals(collapsed, further)
    }

    @Test
    fun partialHeaderDragSnapsToNearestCleanState() {
        setList(rows = 100)
        val h = titleState.titleHeightPx
        assertTrue(h > 0f)

        dragUp(CollapsingTitleTags.Pinned, h * 0.25f)
        assertEquals(0f, titleState.hiddenPx)
        compose.onNodeWithTag(CollapsingTitleTags.SmallTitle).assertDoesNotExist()

        dragUp(CollapsingTitleTags.Pinned, h * 0.75f)
        assertEquals(h, titleState.hiddenPx)
        compose.onNodeWithTag(CollapsingTitleTags.SmallTitle).assertIsDisplayed()
    }

    @Test
    fun draggingThePinnedAreaScrollsTheHeader() {
        setList(rows = 100)
        dragUp(CollapsingTitleTags.Pinned, titleState.titleHeightPx * 2)
        compose.onNodeWithTag(CollapsingTitleTags.SmallTitle).assertIsDisplayed()
    }

    /** Content overflowing by less than the title height must reach its end and stay there, dragged on [from]. */
    private fun assertSmallOverflowReachesEnd(from: String = "list") {
        // A slow drag: the list stops being scrollable part way through hiding the title.
        dragUp(from, titleState.titleHeightPx * 2)
        assertEndFullyVisible()
        compose.mainClock.advanceTimeBy(2_000)
        compose.waitForIdle()
        assertEndFullyVisible()
        // And a fast swipe.
        compose.onNodeWithTag(from).performTouchInput { swipeUp() }
        compose.waitForIdle()
        assertEndFullyVisible()
        compose.mainClock.advanceTimeBy(2_000)
        compose.waitForIdle()
        assertEndFullyVisible()
        compose.onNodeWithTag(CollapsingTitleTags.SmallTitle).assertIsDisplayed()
    }

    private fun assertEndFullyVisible() {
        val end = compose.onNodeWithTag("end").getBoundsInRoot()
        val root = compose.onRoot().getBoundsInRoot()
        assertTrue("end ${end.bottom} below root ${root.bottom}", end.bottom <= root.bottom)
    }

    @Test
    fun scrollingColumnWithSmallOverflowReachesItsEnd() {
        setScaffold(pinned = false, scroll = { rememberScrollState() }) { s ->
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val first = remember { maxHeight } // list area with the title shown
                Column(Modifier.fillMaxSize().testTag("list").verticalScroll(s as ScrollState)) {
                    Box(Modifier.fillMaxWidth().height(first))
                    Text("End", Modifier.height(20.dp).testTag("end"))
                }
            }
        }
        assertSmallOverflowReachesEnd()
    }

    @Test
    fun lazyListWithSmallOverflowReachesItsEnd() {
        setScaffold(pinned = true, scroll = { rememberLazyListState() }) { s ->
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val first = remember { maxHeight }
                LazyColumn(Modifier.fillMaxSize().testTag("list"), state = s as LazyListState) {
                    item { Box(Modifier.fillMaxWidth().height(first)) }
                    item { Text("End", Modifier.height(20.dp).testTag("end")) }
                }
            }
        }
        assertSmallOverflowReachesEnd()
    }

    @Test
    fun lazyListWithSmallOverflowReachesItsEndFromTheHeader() {
        setScaffold(pinned = true, scroll = { rememberLazyListState() }) { s ->
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val first = remember { maxHeight }
                LazyColumn(Modifier.fillMaxSize().testTag("list"), state = s as LazyListState) {
                    item { Box(Modifier.fillMaxWidth().height(first)) }
                    item { Text("End", Modifier.height(20.dp).testTag("end")) }
                }
            }
        }
        assertSmallOverflowReachesEnd(from = CollapsingTitleTags.Pinned)
    }
}
