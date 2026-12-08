package app.unchuko.nav

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** F6: a tab tap more than one page away jumps to the neighbour, then animates only the last page. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class TabJumpTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun jumpStartIsTheTargetsNeighbourOnlyWhenFar() {
        assertNull(tabJumpStart(0, 0))
        assertNull(tabJumpStart(0, 1))
        assertNull(tabJumpStart(2, 1))
        assertEquals(2, tabJumpStart(0, 3))
        assertEquals(1, tabJumpStart(0, 2))
        assertEquals(1, tabJumpStart(3, 0))
        assertEquals(2, tabJumpStart(3, 1))
    }

    private lateinit var pager: PagerState
    private lateinit var scope: CoroutineScope
    private val seen = mutableListOf<Int>()

    private fun pager() {
        compose.setContent {
            pager = rememberPagerState { TAB_PAGE_COUNT }
            scope = rememberCoroutineScope()
            LaunchedEffect(pager) { snapshotFlow { pager.currentPage }.collect { seen += it } }
            Box(Modifier.size(300.dp)) {
                HorizontalPager(pager, Modifier.fillMaxSize()) { Box(Modifier.fillMaxSize()) }
            }
        }
        compose.waitForIdle()
    }

    private fun show(page: Int, reduced: Boolean) {
        compose.mainClock.autoAdvance = false
        compose.runOnIdle { scope.launch { pager.showTabPage(page, reduced) } }
    }

    @Test
    fun farTapSkipsTheMiddlePagesAndAnimatesTheLastOne() {
        pager()
        show(3, reduced = false)
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeBy(100)
        val position = pager.currentPage + pager.currentPageOffsetFraction
        assertTrue("between the neighbour and the target at 100 ms, was $position", position > 2f && position < 3f)
        compose.mainClock.advanceTimeBy(TAB_PAGE_MILLIS.toLong() + 100)
        compose.waitForIdle()
        assertEquals(3, pager.currentPage)
        assertEquals(0f, pager.currentPageOffsetFraction)
        assertFalse("page 1 never shown", 1 in seen)
        assertEquals(listOf(0, 2, 3), seen.distinct())
    }

    @Test
    fun reducedMotionJumpsStraightThere() {
        pager()
        show(3, reduced = true)
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeByFrame()
        assertEquals(3, pager.currentPage)
        assertEquals(0f, pager.currentPageOffsetFraction)
        assertEquals(listOf(0, 3), seen)
    }
}
