package app.unchuko.onboarding

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.semantics.SemanticsActions
import app.unchuko.OnboardingHost
import app.unchuko.appearance.AppIcon
import app.unchuko.appearance.AppearanceViewModel
import app.unchuko.appearance.ICON_NOTICE_MESSAGE
import app.unchuko.data.settings.DownloadSettings
import app.unchuko.data.settings.ThemeSettings
import app.unchuko.design.UnchukoTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class OnboardingFlowTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val theme = MutableStateFlow(ThemeSettings())
    private val appearance = AppearanceViewModel(theme, { t -> theme.update(t) }, { AppIcon.Light })

    /** The real host + Make it yours on fake stores; the shell is a marker. */
    private fun show(
        store: FakeDownloadsStore,
        reduced: Boolean = true,
        update: suspend ((DownloadSettings) -> DownloadSettings) -> Unit = store.update,
    ) {
        compose.setContent {
            UnchukoTheme(reducedMotion = reduced) {
                val settings by store.flow.collectAsState()
                OnboardingHost(
                    settings = settings,
                    update = update,
                    makeItYours = { onDone, onBack -> MakeItYoursScreen(onDone, onBack, appearance) },
                    shell = { Text("SHELL") },
                )
            }
        }
        compose.waitForIdle()
    }

    @Test
    fun stageFollowsSavedProgress() {
        assertEquals(OnboardingStage.Welcome, onboardingStage(DownloadSettings()))
        assertEquals(OnboardingStage.MakeItYours,
            onboardingStage(DownloadSettings(onboardingStep = DownloadSettings.STEP_APPEARANCE)))
        // An unknown stored value never leaves a blank screen.
        assertEquals(OnboardingStage.Welcome, onboardingStage(DownloadSettings(onboardingStep = "bogus")))
        assertEquals(OnboardingStage.Shell, onboardingStage(DownloadSettings(onboarded = true)))
        assertEquals(OnboardingStage.Shell,
            onboardingStage(DownloadSettings(onboarded = true, onboardingStep = DownloadSettings.STEP_APPEARANCE)))
    }

    @Test
    fun newInstallShowsWelcomeThenMakeItYours() {
        val store = FakeDownloadsStore()
        show(store)
        compose.onNodeWithText("Welcome to Unchuko").assertExists()
        compose.onNodeWithText("Get Started").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Make it yours").assertExists()
        compose.onNodeWithText("Welcome to Unchuko").assertDoesNotExist()
        assertEquals(DownloadSettings.STEP_APPEARANCE, store.flow.value.onboardingStep)
        assertFalse(store.flow.value.onboarded)
    }

    @Test
    fun resumesAtMakeItYoursAfterRestart() {
        // Process died on Make it yours: the saved step brings the user back there, not to Welcome or a blank screen.
        val store = FakeDownloadsStore(DownloadSettings(onboardingStep = DownloadSettings.STEP_APPEARANCE))
        show(store)
        compose.onNodeWithText("Make it yours").assertExists()
        compose.onNodeWithText("Welcome to Unchuko").assertDoesNotExist()
        compose.onNodeWithText("SHELL").assertDoesNotExist()
    }

    @Test
    fun backOnMakeItYoursReturnsToWelcome() {
        val store = FakeDownloadsStore(DownloadSettings(onboardingStep = DownloadSettings.STEP_APPEARANCE))
        show(store)
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
        compose.onNodeWithText("Welcome to Unchuko").assertExists()
        assertEquals(DownloadSettings.STEP_WELCOME, store.flow.value.onboardingStep)
        assertFalse(store.flow.value.onboarded)
    }

    @Test
    fun continueSetsOnboarded() {
        val store = FakeDownloadsStore(DownloadSettings(onboardingStep = DownloadSettings.STEP_APPEARANCE))
        show(store)
        compose.onNodeWithText("Continue").performClick()
        compose.waitForIdle()
        assertTrue(store.flow.value.onboarded)
        compose.onNodeWithText("SHELL").assertExists()
        // Tips are still to come for this user.
        assertFalse(store.flow.value.tipsDone)
    }

    @Test
    fun skipKeepsDefaults() {
        val store = FakeDownloadsStore(DownloadSettings(onboardingStep = DownloadSettings.STEP_APPEARANCE))
        show(store)
        compose.onNodeWithText("Skip").performClick()
        compose.waitForIdle()
        assertTrue(store.flow.value.onboarded)
        compose.onNodeWithText("SHELL").assertExists()
        // System theme, default accent, Light icon: nothing written.
        assertEquals(ThemeSettings(), theme.value)
    }

    @Test
    fun skipAfterPicksRestoresDefaults() {
        theme.value = ThemeSettings(highContrast = true)
        val store = FakeDownloadsStore(DownloadSettings(onboardingStep = DownloadSettings.STEP_APPEARANCE))
        show(store)
        compose.onNodeWithText("Dark").performScrollTo().performClick()
        compose.onNode(clickLabel("Blue")).performScrollTo().performClick()
        compose.onNodeWithTag(iconTileTag(AppIcon.Mono)).performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(AppIcon.Mono.key, theme.value.appIcon)

        compose.onNodeWithText("Skip").performClick()
        compose.waitForIdle()
        assertTrue(store.flow.value.onboarded)
        // Skip = defaults: system theme, default accent, Light icon (so no launcher switch at the next stop);
        // settings this screen doesn't offer are left alone.
        assertEquals(ThemeSettings(highContrast = true), theme.value)
        assertNull(appearance.iconNotice.value)
    }

    @Test
    fun failedWritesFallThroughToHome() {
        // DataStore broken: every write throws. The flow still moves on and reaches the shell, never crashes.
        val store = FakeDownloadsStore()
        show(store, update = { throw java.io.IOException("disk full") })
        compose.onNodeWithText("Get Started").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Make it yours").assertExists()
        compose.onNodeWithText("Continue").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("SHELL").assertExists()
    }

    @Test
    fun makeItYoursPreviewFollowsSelection() {
        val store = FakeDownloadsStore(DownloadSettings(onboardingStep = DownloadSettings.STEP_APPEARANCE))
        show(store)
        compose.onNodeWithTag(MAKE_IT_YOURS_PREVIEW)
            .assert(hasContentDescription("Preview: System theme, Iris accent, Light icon"))

        compose.onNodeWithText("Dark").performScrollTo().performClick()
        compose.onNode(clickLabel("Blue")).performScrollTo().performClick()
        compose.onNodeWithTag(iconTileTag(AppIcon.Mono)).performScrollTo().performClick()
        compose.waitForIdle()

        compose.onNodeWithTag(MAKE_IT_YOURS_PREVIEW)
            .assert(hasContentDescription("Preview: Dark theme, Blue accent, Mono icon"))
        assertEquals(AppIcon.Mono.key, theme.value.appIcon)
        // The icon switch is deferred: the user is told when it will show.
        compose.onNodeWithText(ICON_NOTICE_MESSAGE).assertExists()
    }

    @Test
    fun permissionAskedAfterTipsNotOnGetStarted() {
        // Get Started only advances: no permission prompt on Welcome (it comes after the tips, see TipsControllerTest).
        val store = FakeDownloadsStore()
        show(store)
        compose.onNodeWithText("Get Started").performClick()
        compose.waitForIdle()
        assertEquals(DownloadSettings.STEP_APPEARANCE, store.flow.value.onboardingStep)
        // No runtime-permission request went out from Welcome.
        assertNull(shadowOf(compose.activity).lastRequestedPermission)
    }

    @Test
    fun welcomeStaticWhenAnimationsOff() {
        compose.mainClock.autoAdvance = false
        compose.setContent { UnchukoTheme(reducedMotion = true) { WelcomeContent(onGetStarted = {}) } }
        compose.mainClock.advanceTimeByFrame()
        val first = compose.onNodeWithText("Get Started").getBoundsInRoot()
        compose.mainClock.advanceTimeBy(2_000)
        assertEquals(compose.onNodeWithText("Get Started").getBoundsInRoot(), first)
    }

    @Test
    fun welcomeAnimatesWhenAnimationsOn() {
        compose.mainClock.autoAdvance = false
        compose.setContent { UnchukoTheme(reducedMotion = false) { WelcomeContent(onGetStarted = {}) } }
        compose.mainClock.advanceTimeByFrame()
        val first = compose.onNodeWithText("Get Started").getBoundsInRoot()
        // The whole entrance is under 1 s.
        compose.mainClock.advanceTimeBy(1_000)
        val settled = compose.onNodeWithText("Get Started").getBoundsInRoot()
        assertNotEquals(settled.top, first.top)
        assertEquals(16f, (first.top - settled.top).value, 0.5f)
    }

    private fun clickLabel(label: String) = SemanticsMatcher("onClick label $label") {
        it.config.getOrElseNullable(SemanticsActions.OnClick) { null }?.label == label
    }
}
