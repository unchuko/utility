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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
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
import app.unchuko.design.motion.UMotion
import app.unchuko.nav.Appearance
import app.unchuko.nav.Player
import app.unchuko.nav.SWIPED_AWAY_POP_MS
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
    private var swipedAway by mutableStateOf(false)
    private var chromeTaps = 0

    private fun shell(reduced: Boolean = false) {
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
                    composable<Tabs> {
                        val leaving = chrome.tieTo(
                            this,
                            reduced,
                            enterMillis = if (swipedAway) SWIPED_AWAY_POP_MS else UMotion.MediumMillis,
                            onShown = { swipedAway = false },
                        )
                        CompositionLocalProvider(LocalBottomInset provides frozenWhile(leaving, overlay)) {
                            Box(Modifier.fillMaxSize()) {
                                Spacer(Modifier.width(10.dp).height(LocalBottomInset.current).testTag("inset"))
                            }
                        }
                    }
                    composable<Appearance> { Box(Modifier.fillMaxSize().testTag("appearance")) }
                    composable<Player> { Box(Modifier.fillMaxSize().testTag("player")) }
                }
                if (chrome.composed) {
                    Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(60.dp).testTag("chromeSlot")) {
                        Box(
                            Modifier.fillMaxSize().tabChrome(chrome).clickable { chromeTaps++ }
                                .semantics { contentDescription = "Mini player" },
                        )
                    }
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

    @Test
    fun swipeAwayTimingIsForThatOnePopOnly() {
        shell()
        compose.runOnIdle { nav.navigate(Player(1)) }
        compose.waitForIdle()
        compose.runOnIdle { swipedAway = true; nav.popBackStack() }
        compose.waitForIdle()
        assertFalse("cleared once the tabs are back", swipedAway)
        compose.runOnIdle { nav.navigate(Appearance) }
        compose.waitForIdle()
        go { nav.popBackStack() }
        compose.mainClock.advanceTimeBy(SWIPED_AWAY_POP_MS.toLong())
        assertTrue("a later pop still takes 250 ms, was ${chrome.fraction}", chrome.fraction < 1f)
    }

    @Test
    fun fadingChromeTakesNoTapsOrFocus() {
        shell()
        compose.onNodeWithContentDescription("Mini player").performClick()
        assertEquals(1, chromeTaps)
        go { nav.navigate(Appearance) }
        compose.mainClock.advanceTimeBy(40)
        assertTrue(chrome.composed)
        assertFalse(chrome.interactive)
        compose.onNodeWithContentDescription("Mini player").assertDoesNotExist()
        compose.onNodeWithTag("chromeSlot").performClick()
        compose.mainClock.advanceTimeByFrame()
        assertEquals("tap during the exit is swallowed", 1, chromeTaps)
    }

    @Test
    fun chromeIsInteractiveAgainAfterThePop() {
        shell()
        compose.runOnIdle { nav.navigate(Appearance) }
        compose.waitForIdle()
        compose.runOnIdle { nav.popBackStack() }
        compose.waitForIdle()
        assertTrue(chrome.interactive)
        compose.onNodeWithContentDescription("Mini player").performClick()
        assertEquals(1, chromeTaps)
    }
}
