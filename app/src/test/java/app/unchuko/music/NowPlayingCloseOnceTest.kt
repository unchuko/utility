package app.unchuko.music

import android.app.Application
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import app.unchuko.design.UnchukoTheme
import app.unchuko.design.components.USheet
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Now Playing's close pops the back stack, so it must pop once however many paths reach it. These harnesses use the
 * same wiring as NowPlayingScreen: [rememberOnce] around the pop, the playback-ended LaunchedEffect, the More sheet's
 * "Stop playback" (stop, then dismiss(close)), and the swipe-down throw.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class NowPlayingCloseOnceTest {
    @get:Rule
    val compose = createComposeRule()

    private var pops = 0

    @Test
    fun stopPlaybackPopsExactlyOnce() {
        var playing by mutableStateOf(true)
        compose.setContent {
            UnchukoTheme {
                val close = rememberOnce { pops++ }
                if (!playing) {
                    LaunchedEffect(Unit) { close() } // controller.stop() nulls nowPlaying: the screen closes itself
                } else {
                    USheet(onDismiss = {}) {
                        // "Stop playback": stop at once (the content leaves mid-slide), close after the slide.
                        Text("Stop", Modifier.testTag("stop").clickable { playing = false; dismiss(close) })
                    }
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithTag("stop").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()

        assertEquals(1, pops)
    }

    @Test
    fun aThrowAfterAnotherClosePopsNothingMore() {
        lateinit var close: () -> Unit
        compose.setContent {
            UnchukoTheme {
                close = rememberOnce { pops++ }
                val offset = remember { Animatable(0f) }
                Box(
                    Modifier.fillMaxSize().testTag("screen")
                        .dragToDismiss(offset, rememberCoroutineScope(), reduced = false, onDismiss = close),
                )
            }
        }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        compose.onNodeWithTag("screen").performTouchInput { swipeDown(startY = top + 10f, endY = bottom * 0.6f) }
        compose.mainClock.advanceTimeByFrame()
        compose.runOnIdle { close() } // Back (or the grabber, or playback ending) during the throw
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()

        assertEquals(1, pops)
    }
}
