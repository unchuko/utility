package app.unchuko.ui

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import app.unchuko.nav.Appearance
import app.unchuko.nav.Tabs
import app.unchuko.nav.navEnter
import app.unchuko.nav.navExit
import app.unchuko.nav.navPopEnter
import app.unchuko.nav.navPopExit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** F1: the tab chrome follows the Tabs destination's transition, and a leaving Tabs screen keeps its inset. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class TabChromeTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var nav: NavHostController
    private val chrome = TabChrome()
    private var overlay by mutableStateOf(80.dp)

    private fun shell(reduced: Boolean = false) {
        compose.setContent {
            nav = rememberNavController()
            Box(Modifier.size(400.dp)) {
                NavHost(
                    navController = nav,
                    startDestination = Tabs,
                    enterTransition = { navEnter(reduced) },
                    exitTransition = { navExit(reduced) },
                    popEnterTransition = { navPopEnter(reduced, swipedAway = false) },
                    popExitTransition = { navPopExit(reduced, swipedAway = false) },
                ) {
                    composable<Tabs> {
                        val leaving = chrome.tieTo(this, reduced)
                        CompositionLocalProvider(LocalBottomInset provides frozenWhile(leaving, overlay)) {
                            Box(Modifier.fillMaxSize()) {
                                Spacer(Modifier.width(10.dp).height(LocalBottomInset.current).testTag("inset"))
                            }
                        }
                    }
                    composable<Appearance> { Box(Modifier.fillMaxSize().testTag("appearance")) }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun go(action: () -> Unit) {
        compose.mainClock.autoAdvance = false
        compose.runOnIdle(action)
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeByFrame()
    }

    private fun insetHeight(): Dp = compose.onNodeWithTag("inset", useUnmergedTree = true).getBoundsInRoot().let { it.bottom - it.top }

    @Test
    fun chromeIsShownOnTheTabs() {
        shell()
        assertTrue(chrome.composed)
        assertEquals(1f, chrome.fraction)
    }

    @Test
    fun chromeLeavesWithTheTabsTransitionNotOnFrameZero() {
        shell()
        go { nav.navigate(Appearance) }
        compose.mainClock.advanceTimeBy(60)
        assertTrue("still composed while the Tabs screen leaves", chrome.composed)
        assertTrue("part way out, was ${chrome.fraction}", chrome.fraction > 0f && chrome.fraction < 1f)
        compose.mainClock.advanceTimeBy(600)
        compose.mainClock.advanceTimeByFrame()
        assertFalse("gone once the Tabs screen is", chrome.composed)
        assertEquals(0f, chrome.fraction)
    }

    @Test
    fun chromeComesBackWithThePop() {
        shell()
        compose.runOnIdle { nav.navigate(Appearance) }
        compose.waitForIdle()
        assertFalse(chrome.composed)
        go { nav.popBackStack() }
        compose.mainClock.advanceTimeBy(60)
        assertTrue(chrome.composed)
        assertTrue("part way in, was ${chrome.fraction}", chrome.fraction > 0f && chrome.fraction < 1f)
        compose.mainClock.advanceTimeBy(600)
        compose.mainClock.advanceTimeByFrame()
        assertEquals(1f, chrome.fraction)
    }

    @Test
    fun leavingTabsScreenKeepsItsInset() {
        shell()
        assertEquals(80.dp, insetHeight())
        go { nav.navigate(Appearance) }
        overlay = 0.dp // e.g. the mini player shrinking away meanwhile
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeBy(50)
        assertEquals("frozen while leaving", 80.dp, insetHeight())
    }

    @Test
    fun shownTabsScreenFollowsTheInset() {
        shell()
        overlay = 140.dp
        compose.waitForIdle()
        assertEquals(140.dp, insetHeight())
    }

    @Test
    fun reducedMotionHidesTheChromeAtOnce() {
        shell(reduced = true)
        go { nav.navigate(Appearance) }
        assertEquals("composed=${chrome.composed}", 0f, chrome.fraction)
        repeat(3) { compose.mainClock.advanceTimeByFrame() }
        assertFalse(chrome.composed)
    }
}
