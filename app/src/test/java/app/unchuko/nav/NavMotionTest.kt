package app.unchuko.nav

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import kotlin.reflect.KClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** NavHost motion (F2): which transition each route gets, pops included, and reduced motion. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class NavMotionTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var nav: NavHostController

    private fun host(reduced: Boolean = false, swipedAway: Boolean = false) {
        compose.setContent {
            nav = rememberNavController()
            Box(Modifier.size(400.dp)) {
                NavHost(
                    navController = nav,
                    startDestination = Tabs,
                    enterTransition = { navEnter(reduced) },
                    exitTransition = { navExit(reduced) },
                    popEnterTransition = { navPopEnter(reduced, swipedAway) },
                    popExitTransition = { navPopExit(reduced, swipedAway) },
                ) {
                    composable<Tabs> { Box(Modifier.fillMaxSize().testTag("tabs")) }
                    composable<Appearance> { Box(Modifier.fillMaxSize().testTag("appearance")) }
                    composable<Player> { Box(Modifier.fillMaxSize().testTag("player")) }
                    composable<NowPlaying> { Box(Modifier.fillMaxSize().testTag("nowPlaying")) }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun go(action: () -> Unit, millis: Long = 100) {
        compose.mainClock.autoAdvance = false
        compose.runOnIdle(action)
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeBy(millis)
    }

    private fun bounds(tag: String) = compose.onNodeWithTag(tag).getBoundsInRoot()

    @Test
    fun playerScreensAreModalAndTheRestHierarchy() {
        host()
        fun motion(route: KClass<out Any>) = navMotionOf(nav.graph.first { it.hasRoute(route) })
        assertEquals(NavMotion.Modal, motion(Player::class))
        assertEquals(NavMotion.Modal, motion(NowPlaying::class))
        assertEquals(NavMotion.Axis, motion(Tabs::class))
        assertEquals(NavMotion.Axis, motion(Appearance::class))
        assertEquals(NavMotion.Axis, navMotionOf(null))
    }

    @Test
    fun hierarchyPushSlidesInFromTheEnd() {
        host()
        go({ nav.navigate(Appearance) })
        val b = bounds("appearance")
        assertTrue("pushed screen offset towards the end, was ${b.left}", b.left > 0.dp && b.left <= 40.dp)
        assertEquals(0.dp, b.top)
        assertTrue("covered screen moves towards the start", bounds("tabs").left < 0.dp)
    }

    @Test
    fun hierarchyPopSlidesBackFromTheStart() {
        host()
        compose.runOnIdle { nav.navigate(Appearance) }
        compose.waitForIdle()
        go({ nav.popBackStack() })
        assertTrue("uncovered screen comes back from the start", bounds("tabs").left < 0.dp)
        assertTrue("popped screen leaves towards the end", bounds("appearance").left > 0.dp)
    }

    @Test
    fun playerRisesAsAModalOverAStillScreen() {
        host()
        go({ nav.navigate(Player(1)) })
        val b = bounds("player")
        assertEquals(0.dp, b.left)
        assertTrue("modal rises from below, was ${b.top}", b.top > 0.dp && b.top <= 50.dp)
        assertEquals(0.dp, bounds("tabs").left)
        assertEquals(0.dp, bounds("tabs").top)
    }

    @Test
    fun nowPlayingDropsAwayAsAModal() {
        host()
        compose.runOnIdle { nav.navigate(NowPlaying) }
        compose.waitForIdle()
        go({ nav.popBackStack() })
        assertTrue("modal drops down", bounds("nowPlaying").top > 0.dp)
        assertEquals(0.dp, bounds("nowPlaying").left)
        assertEquals(0.dp, bounds("tabs").left)
    }

    @Test
    fun modalCloseTakesItsFullExitButASwipeAwayPopIsShort() {
        host(swipedAway = false)
        compose.runOnIdle { nav.navigate(Player(1)) }
        compose.waitForIdle()
        go({ nav.popBackStack() }, millis = SWIPED_AWAY_POP_MS + 20L)
        compose.onNodeWithTag("player").assertExists()
    }

    @Test
    fun swipeAwayPopKeepsThe200MsFade() {
        host(swipedAway = true)
        compose.runOnIdle { nav.navigate(Player(1)) }
        compose.waitForIdle()
        go({ nav.popBackStack() }, millis = 50)
        assertEquals("no slide after a swipe-away", 0.dp, bounds("player").top)
        compose.mainClock.advanceTimeBy(SWIPED_AWAY_POP_MS.toLong())
        compose.mainClock.advanceTimeByFrame()
        compose.onNodeWithTag("player").assertDoesNotExist()
    }

    @Test
    fun reducedMotionSwapsAtOnce() {
        host(reduced = true)
        go({ nav.navigate(Appearance) }, millis = 0)
        compose.mainClock.advanceTimeByFrame()
        assertEquals(0.dp, bounds("appearance").left)
        repeat(3) { compose.mainClock.advanceTimeByFrame() }
        compose.onNodeWithTag("tabs").assertDoesNotExist()
        go({ nav.navigate(Player(1)) }, millis = 0)
        compose.mainClock.advanceTimeByFrame()
        assertEquals(0.dp, bounds("player").top)
    }
}
