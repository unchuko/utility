package app.unchuko.design

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import app.unchuko.design.components.CollapsingLargeTitleScaffold
import app.unchuko.design.components.CollapsingTitleState
import app.unchuko.design.components.CollapsingTitleTags
import app.unchuko.design.components.rememberCollapsingTitleState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** A drag on the header runs through the nested-scroll chain, like a drag on the list. */
@RunWith(RobolectricTestRunner::class)
class CollapsingHeaderNestedScrollTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var titleState: CollapsingTitleState
    private lateinit var list: LazyListState
    private lateinit var chips: ScrollState
    private var pulledDownPx = 0f
    private var pulledSources = mutableSetOf<NestedScrollSource>()
    private var chipTaps = 0

    /** Stands in for a parent pull-to-refresh: records the downward leftover it is offered. */
    private val parent = object : NestedScrollConnection {
        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
            if (available.y > 0f) {
                pulledDownPx += available.y
                pulledSources += source
            }
            return Offset.Zero
        }
    }

    private fun show(rows: Int = 100, topBarCovered: Boolean = false, field: Boolean = false) {
        compose.setContent {
            UnchukoTheme {
                list = rememberLazyListState()
                chips = rememberScrollState()
                titleState = rememberCollapsingTitleState()
                Box(Modifier.fillMaxSize().nestedScroll(parent)) {
                    CollapsingLargeTitleScaffold(
                        title = "Library",
                        scrollState = list,
                        state = titleState,
                        topBarCovered = topBarCovered,
                        pinned = {
                            if (field) {
                                var text by remember { mutableStateOf("") }
                                BasicTextField(text, { text = it }, Modifier.fillMaxWidth().testTag("field"))
                            }
                            Row(Modifier.testTag("chips").horizontalScroll(chips)) {
                                repeat(12) { i ->
                                    Text(
                                        "Chip $i",
                                        Modifier.width(90.dp).height(32.dp).clickable { chipTaps++ },
                                    )
                                }
                            }
                        },
                    ) {
                        LazyColumn(Modifier.fillMaxSize().testTag("list"), state = list) {
                            items(rows) { Text("Row $it", Modifier.height(60.dp)) }
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun dragDown(tag: String, px: Float) {
        compose.onNodeWithTag(tag).performTouchInput {
            val total = px + viewConfiguration.touchSlop
            down(center)
            repeat(20) { moveBy(Offset(0f, total / 20), delayMillis = 50) }
            advanceEventTime(300)
            up()
        }
        compose.waitForIdle()
    }

    @Test
    fun pullDownOnThePinnedAreaAtTheTopReachesTheParent() {
        show()
        dragDown(CollapsingTitleTags.Pinned, 300f)
        assertTrue("parent saw $pulledDownPx px", pulledDownPx > 250f)
        assertEquals(setOf(NestedScrollSource.UserInput), pulledSources)
        assertEquals(0f, titleState.hiddenPx)
        assertEquals(0, list.firstVisibleItemIndex)
    }

    @Test
    fun pullDownOnTheBigTitleAtTheTopReachesTheParent() {
        show()
        dragDown(CollapsingTitleTags.BigTitle, 300f)
        assertTrue(pulledDownPx > 250f)
    }

    @Test
    fun pullDownOnTheHeaderWhileScrolledScrollsTheListBeforeTheParent() {
        show()
        compose.onNodeWithTag("list").performTouchInput { swipeUp() }
        compose.waitForIdle()
        val before = list.firstVisibleItemIndex * 1_000 + list.firstVisibleItemScrollOffset
        assertTrue(before > 0)
        pulledDownPx = 0f

        dragDown(CollapsingTitleTags.Pinned, 100f)

        val after = list.firstVisibleItemIndex * 1_000 + list.firstVisibleItemScrollOffset
        assertTrue("list went back: $before -> $after", after < before)
        assertEquals(0f, pulledDownPx)
    }

    @Test
    fun touchingTheHeaderStopsAFling() {
        show(rows = 2_000)
        compose.mainClock.autoAdvance = false
        compose.onNodeWithTag("list").performTouchInput { swipeUp(durationMillis = 50) }
        compose.mainClock.advanceTimeBy(200)
        assertTrue("fling running before the touch", list.isScrollInProgress)

        compose.onNodeWithTag(CollapsingTitleTags.Pinned).performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(50)
        // The held finger owns the scroll now (so isScrollInProgress stays on), but nothing moves.
        val stoppedAt = list.firstVisibleItemIndex to list.firstVisibleItemScrollOffset
        compose.mainClock.advanceTimeBy(2_000)
        assertEquals(stoppedAt, list.firstVisibleItemIndex to list.firstVisibleItemScrollOffset)
        compose.onNodeWithTag(CollapsingTitleTags.Pinned).performTouchInput { up() }
        compose.mainClock.advanceTimeBy(500)
        assertFalse("no fling left after the release", list.isScrollInProgress)
        assertEquals(stoppedAt, list.firstVisibleItemIndex to list.firstVisibleItemScrollOffset)
        compose.mainClock.autoAdvance = true
    }

    @Test
    fun aTitleCollapseWithTheFieldFocusedDoesNotMoveTheList() {
        show(field = true)
        compose.onNodeWithTag("list").performScrollToIndex(5)
        compose.onNodeWithTag("field").performClick()
        compose.onNodeWithTag("field").assertIsFocused()
        val before = list.firstVisibleItemIndex to list.firstVisibleItemScrollOffset

        // Collapse the title in steps (the header shrinks under the focused field), then expand it again.
        val h = titleState.titleHeightPx
        assertTrue(h > 0f)
        for (i in 1..10) {
            compose.runOnIdle { titleState.updateHidden(h * i / 10) }
            compose.waitForIdle()
        }
        compose.runOnIdle { titleState.updateHidden(0f) }
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()

        assertEquals(before, list.firstVisibleItemIndex to list.firstVisibleItemScrollOffset)
        assertFalse(list.isScrollInProgress)
    }

    @Test
    fun aContentFlingWithTheFieldFocusedKeepsGoingAsTheTitleCollapses() {
        show(rows = 2_000, field = true)
        compose.onNodeWithTag("field").performClick()
        compose.onNodeWithTag("field").assertIsFocused()
        compose.mainClock.autoAdvance = false
        compose.onNodeWithTag("list").performTouchInput { swipeUp(durationMillis = 50) }
        var frames = 0
        while (!titleState.isFullyHidden && frames < 60) {
            compose.mainClock.advanceTimeByFrame()
            frames++
        }
        assertTrue(titleState.isFullyHidden)
        compose.mainClock.advanceTimeBy(100)
        assertTrue("fling still running once the title is hidden", list.isScrollInProgress)
        compose.mainClock.autoAdvance = true
    }

    @Test
    fun pinnedChildrenKeepHorizontalDragsAndTaps() {
        show()
        compose.onNodeWithText("Chip 1").performClick()
        assertEquals(1, chipTaps)

        compose.onNodeWithTag("chips").performTouchInput { swipeLeft() }
        compose.waitForIdle()
        assertTrue(chips.value > 0)
        assertEquals(0, list.firstVisibleItemIndex)
        assertEquals(0f, titleState.hiddenPx)
        assertEquals(0f, pulledDownPx)
        assertEquals(1, chipTaps) // the drag didn't tap
    }

    @Test
    fun coveredTopBarDropsItsHeading() {
        show(topBarCovered = true)
        compose.onNodeWithTag("list").performTouchInput { swipeUp() }
        compose.waitForIdle()
        assertTrue(titleState.smallTitleVisible)
        // The small title is up (so the big one has no semantics) but covered: no "Library" heading at all.
        compose.onAllNodes(isHeading() and hasText("Library")).assertCountEquals(0)
        assertEquals(0, compose.onAllNodesWithText("Library").fetchSemanticsNodes().size)
    }

    @Test
    fun uncoveredTopBarKeepsOneHeading() {
        show()
        compose.onNodeWithTag("list").performTouchInput { swipeUp() }
        compose.waitForIdle()
        compose.onAllNodes(isHeading() and hasText("Library")).assertCountEquals(1)
    }
}
