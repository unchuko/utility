package app.unchuko.player

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.unchuko.data.entities.MediaKind
import app.unchuko.design.UnchukoTheme
import app.unchuko.library.FakeLibraryDao
import app.unchuko.library.libraryItem
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** F4: the mini player rises in / sinks away instead of cutting, and fades through between video and bar. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class PlayerMiniBarTest {
    @get:Rule
    val compose = createComposeRule()

    // Never connects: the provisional now-playing state is enough for the bar.
    private val controller = PlayerController(FakeLibraryDao(), { })
    private val song = libraryItem(1, "youtube.com", kind = MediaKind.Audio, title = "Midnight City")

    private fun bar(reduced: Boolean = false) {
        startKoin { modules(module { single { controller } }) }
        compose.setContent {
            UnchukoTheme(reducedMotion = reduced) {
                Box(Modifier.fillMaxWidth().testTag("slot")) { PlayerMiniBar(onOpen = {}) }
            }
        }
        compose.waitForIdle()
    }

    @After
    fun tearDown() = stopKoin()

    private fun slotHeight(): Dp = compose.onNodeWithTag("slot").getBoundsInRoot().let { it.bottom - it.top }

    private fun change(action: () -> Unit, millis: Long) {
        compose.mainClock.autoAdvance = false
        compose.runOnIdle(action)
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeBy(millis)
    }

    @Test
    fun barRisesInOverTime() {
        bar()
        assertEquals(0.dp, slotHeight())
        change({ controller.play(song) }, millis = 80)
        val mid = slotHeight()
        compose.mainClock.advanceTimeBy(400)
        val full = slotHeight()
        assertTrue("part way open at 80 ms: $mid of $full", mid > 0.dp && mid < full)
    }

    @Test
    fun barSinksAwayKeepingItsContent() {
        bar()
        compose.runOnIdle { controller.play(song) }
        compose.waitForIdle()
        val full = slotHeight()
        change({ controller.removeFromQueue(setOf(1)) }, millis = 60)
        compose.onNodeWithText("Midnight City").assertExists()
        assertTrue("part way closed", slotHeight() in 1.dp..<full)
        compose.mainClock.advanceTimeBy(400)
        compose.onNodeWithText("Midnight City").assertDoesNotExist()
        assertEquals(0.dp, slotHeight())
    }

    @Test
    fun reducedMotionShowsAndHidesAtOnce() {
        bar(reduced = true)
        change({ controller.play(song) }, millis = 0)
        compose.mainClock.advanceTimeByFrame()
        compose.onNodeWithText("Midnight City").assertExists()
        val full = slotHeight()
        assertTrue(full > 0.dp)
        change({ controller.removeFromQueue(setOf(1)) }, millis = 0)
        compose.mainClock.advanceTimeByFrame()
        compose.onNodeWithText("Midnight City").assertDoesNotExist()
    }

    @Test
    fun audioBarFadesThroughToTheMiniVideo() {
        val clip = libraryItem(2, "youtube.com", kind = MediaKind.Video, title = "Clip")
        bar()
        compose.runOnIdle { controller.play(clip, audioOnly = true) }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Stop").assertDoesNotExist() // the audio bar, not the mini video
        change({ controller.play(clip, audioOnly = false) }, millis = 40)
        // Fade-through: the bar is still fading out while the mini video is already composed.
        compose.onNodeWithContentDescription("Stop").assertExists()
        assertTrue(compose.onAllNodesWithTextCount("Clip") >= 2)
        compose.mainClock.advanceTimeBy(500)
        assertEquals(1, compose.onAllNodesWithTextCount("Clip"))
    }

    private fun androidx.compose.ui.test.junit4.ComposeContentTestRule.onAllNodesWithTextCount(text: String) =
        onAllNodes(androidx.compose.ui.test.hasText(text)).fetchSemanticsNodes().size
}
