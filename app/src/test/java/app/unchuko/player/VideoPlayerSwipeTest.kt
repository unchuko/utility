package app.unchuko.player

import android.app.Application
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import app.unchuko.data.entities.MediaKind
import app.unchuko.design.UnchukoTheme
import app.unchuko.library.FakeLibraryDao
import app.unchuko.library.libraryItem
import kotlin.test.assertEquals
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The video screen's wiring: a swipe-down minimize leaves via onSwipedAway once, after its throw; ⌄ via onClose. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class VideoPlayerSwipeTest {
    @get:Rule
    val compose = createComposeRule()

    private var swipedAway = 0
    private var closed = 0

    @Before
    fun setUp() {
        startKoin {
            modules(
                module {
                    // Never connects: the screen renders without a playback service.
                    single { PlayerController(FakeLibraryDao(), { it(null) }) }
                    single { AutoPip() }
                },
            )
        }
        compose.setContent {
            UnchukoTheme {
                VideoPlayerScreen(
                    item = libraryItem(1, "youtube.com", kind = MediaKind.Video, title = "Clip"),
                    onAudioOnly = {},
                    onClose = { closed++ },
                    canMinimize = true,
                    onSwipedAway = { swipedAway++ },
                )
            }
        }
    }

    @After
    fun tearDown() = stopKoin()

    @Test
    fun aFlickDownMinimizesViaOnSwipedAwayOnceAfterTheThrow() {
        compose.mainClock.autoAdvance = false
        // A short, fast flick on the stage (the top of the screen).
        compose.onRoot().performTouchInput {
            swipeDown(startY = width * 0.2f, endY = width * 0.4f, durationMillis = 30)
        }
        compose.mainClock.advanceTimeByFrame()
        assertEquals(0, swipedAway, "the hand-off waits for the throw")

        compose.mainClock.advanceTimeBy(1_000)
        assertEquals(1, swipedAway)
        assertEquals(0, closed)

        // Leaving: further swipes and ⌄ do nothing.
        compose.onRoot().performTouchInput {
            swipeDown(startY = width * 0.2f, endY = width * 0.4f, durationMillis = 30)
        }
        compose.mainClock.advanceTimeBy(1_000)
        assertEquals(1, swipedAway)
        assertEquals(0, closed)
    }

    @Test
    fun theMinimizeButtonLeavesViaOnCloseAtOnce() {
        compose.onNodeWithContentDescription("Minimize").performClick()
        compose.waitForIdle()
        assertEquals(1, closed)
        assertEquals(0, swipedAway)
    }
}
