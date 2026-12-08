package app.unchuko.design

import android.os.Looper
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.SnapSpec
import androidx.compose.animation.core.TweenSpec
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import app.unchuko.design.motion.LocalReducedMotion
import app.unchuko.design.motion.UMotion
import app.unchuko.design.motion.containerEnter
import app.unchuko.design.motion.fadeThrough
import app.unchuko.design.motion.modalEnter
import app.unchuko.design.motion.orSnap
import app.unchuko.design.motion.rememberReducedMotion
import app.unchuko.design.motion.sharedAxisX
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class MotionTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val scaleUri = Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE)

    private fun setScale(scale: Float) {
        val resolver = compose.activity.contentResolver
        Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, scale)
        resolver.notifyChange(scaleUri, null) // what the system does on a settings write
        shadowOf(Looper.getMainLooper()).idle()
        compose.waitForIdle()
    }

    @After
    fun restoreScale() {
        Settings.Global.putFloat(compose.activity.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
    }

    // --- Reduced-motion detection ---

    @Test
    fun reducedMotionFollowsTheSettingLive() {
        var seen: Boolean? = null
        compose.setContent { seen = rememberReducedMotion() }
        compose.waitForIdle()
        assertEquals(false, seen)

        setScale(0f)
        assertEquals(true, seen)

        setScale(0.5f) // slowed down or sped up is not "removed"
        assertEquals(false, seen)
    }

    @Test
    fun startsReducedWhenAnimationsAreAlreadyOff() {
        Settings.Global.putFloat(compose.activity.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        var seen: Boolean? = null
        compose.setContent { seen = rememberReducedMotion() }
        compose.waitForIdle()
        assertEquals(true, seen)
    }

    @Test
    fun observerIsUnregisteredWhenLeavingTheComposition() {
        val resolver = shadowOf(compose.activity.contentResolver)
        var shown by mutableStateOf(true)
        compose.setContent { if (shown) rememberReducedMotion() }
        compose.waitForIdle()
        assertEquals(1, resolver.getContentObservers(scaleUri).size)

        shown = false
        compose.waitForIdle()
        assertTrue(resolver.getContentObservers(scaleUri).isEmpty())
    }

    @Test
    fun themeProvidesReducedMotionToAnyScreen() {
        var seen: Boolean? = null
        compose.setContent { UnchukoTheme { seen = LocalReducedMotion.current } }
        compose.waitForIdle()
        assertEquals(false, seen)

        setScale(0f)
        assertEquals(true, seen)
    }

    // --- Tokens ---

    @Test
    fun durationTokens() {
        assertEquals(100, UMotion.MicroMillis)
        assertEquals(90, UMotion.FadeThroughOutMillis)
        assertEquals(210, UMotion.FadeThroughInMillis)
        assertEquals(150, UMotion.ShortMillis)
        assertEquals(250, UMotion.MediumMillis)
        assertEquals(350, UMotion.LongMillis)
        assertEquals(200, UMotion.ContainerExitMillis)
        assertEquals(350, UMotion.NavAxisMillis)
        assertEquals(250, UMotion.OnboardingAxisMillis)
        // A fade-through is one 300 ms beat.
        assertEquals(300, UMotion.FadeThroughOutMillis + UMotion.FadeThroughInMillis)
    }

    @Test
    fun easingsAreCurvedNotLinear() {
        listOf(UMotion.EmphasizedDecelerate, UMotion.EmphasizedAccelerate, UMotion.Standard).forEach {
            assertEquals(0f, it.transform(0f), 0.001f)
            assertEquals(1f, it.transform(1f), 0.001f)
        }
        assertTrue("decelerate is ahead at the midpoint", UMotion.EmphasizedDecelerate.transform(0.5f) > 0.8f)
        assertTrue("accelerate is behind at the midpoint", UMotion.EmphasizedAccelerate.transform(0.5f) < 0.2f)
        assertTrue("standard eases out", UMotion.Standard.transform(0.5f) > 0.6f)
    }

    @Test
    fun springTokens() {
        val throwSpec = UMotion.throwSpring<Float>()
        assertEquals(0.75f, throwSpec.dampingRatio)
        assertEquals(androidx.compose.animation.core.Spring.StiffnessMediumLow, throwSpec.stiffness)
        val settle = UMotion.settleSpring<Float>()
        assertEquals(0.8f, settle.dampingRatio)
        assertEquals(androidx.compose.animation.core.Spring.StiffnessMedium, settle.stiffness)
    }

    @Test
    fun specsSnapOnlyWhenReduced() {
        val spec = UMotion.enterTween<Float>(UMotion.MediumMillis, delayMillis = 60)
        assertTrue(spec.orSnap(reduced = true) is SnapSpec)
        val kept = spec.orSnap(reduced = false) as TweenSpec
        assertEquals(250, kept.durationMillis)
        assertEquals(60, kept.delay)
        assertEquals(UMotion.EmphasizedDecelerate, kept.easing)
    }

    // --- Transition helpers (paused clock, a few frames after the change) ---

    private fun frames(n: Int = 2) = repeat(n) { compose.mainClock.advanceTimeByFrame() }

    private fun swapPages(transition: String, reduced: Boolean) {
        var page by mutableStateOf(0)
        compose.setContent {
            Box(Modifier.size(300.dp)) {
                AnimatedContent(
                    targetState = page,
                    transitionSpec = {
                        if (transition == "axis") sharedAxisX(forward = true, reduced = reduced) else fadeThrough(reduced)
                    },
                    label = "test",
                ) { Box(Modifier.fillMaxSize().testTag("page$it")) }
            }
        }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        page = 1
        compose.waitForIdle()
        frames()
    }

    @Test
    fun sharedAxisXSlidesInFromTheEnd() {
        swapPages("axis", reduced = false)
        val left = compose.onNodeWithTag("page1").getBoundsInRoot().left
        assertTrue("new page offset towards the end, was $left", left > 0.dp && left <= 30.dp)
        compose.onNodeWithTag("page0").assertExists()
    }

    @Test
    fun sharedAxisXIsStaticWhenReduced() {
        swapPages("axis", reduced = true)
        assertEquals(0.dp, compose.onNodeWithTag("page1").getBoundsInRoot().left)
        compose.onNodeWithTag("page0").assertDoesNotExist()
    }

    @Test
    fun fadeThroughKeepsTheOldPageDuringItsExit() {
        swapPages("fade", reduced = false)
        compose.onNodeWithTag("page0").assertExists()
        compose.mainClock.advanceTimeBy(UMotion.FadeThroughOutMillis + UMotion.FadeThroughInMillis + 50L)
        compose.onNodeWithTag("page0").assertDoesNotExist()
    }

    @Test
    fun fadeThroughSwapsAtOnceWhenReduced() {
        swapPages("fade", reduced = true)
        compose.onNodeWithTag("page0").assertDoesNotExist()
        compose.onNodeWithTag("page1").assertExists()
    }

    private fun showContainer(kind: String, reduced: Boolean) {
        var visible by mutableStateOf(false)
        compose.setContent {
            Box(Modifier.size(300.dp)) {
                AnimatedVisibility(
                    visible = visible,
                    enter = if (kind == "modal") modalEnter(reduced) else containerEnter(reduced = reduced),
                    modifier = Modifier.testTag("outer"),
                ) { Box(Modifier.fillMaxWidth().height(100.dp).testTag("inner")) }
            }
        }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        visible = true
        compose.waitForIdle()
        frames()
    }

    @Test
    fun containerExpandsOverTime() {
        showContainer("container", reduced = false)
        val h = compose.onNodeWithTag("outer").getBoundsInRoot().let { it.bottom - it.top }
        assertTrue("still expanding, was $h", h < 100.dp)
    }

    @Test
    fun containerIsFullSizeOnTheFirstFramesWhenReduced() {
        showContainer("container", reduced = true)
        val h = compose.onNodeWithTag("outer").getBoundsInRoot().let { it.bottom - it.top }
        assertEquals(100.dp, h)
    }

    @Test
    fun modalRisesFromBelow() {
        showContainer("modal", reduced = false)
        val top = compose.onNodeWithTag("inner").getBoundsInRoot().top
        assertTrue("offset down by up to 1/8 of the height, was $top", top > 0.dp && top <= 12.5.dp)
    }

    @Test
    fun modalIsInPlaceWhenReduced() {
        showContainer("modal", reduced = true)
        assertEquals(0.dp, compose.onNodeWithTag("inner").getBoundsInRoot().top)
    }
}
