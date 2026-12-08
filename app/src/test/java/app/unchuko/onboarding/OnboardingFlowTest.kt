package app.unchuko.onboarding

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.unchuko.design.components.spotlightTarget
import app.unchuko.OnboardingHost
import app.unchuko.appearance.AppIcon
import app.unchuko.appearance.AppearanceViewModel
import app.unchuko.appearance.ICON_NOTICE_MESSAGE
import app.unchuko.data.settings.DownloadSettings
import app.unchuko.data.settings.ThemeSettings
import app.unchuko.design.Accent
import app.unchuko.design.AccentPreset
import app.unchuko.design.ThemeMode
import app.unchuko.design.UnchukoTheme
import app.unchuko.lock.LockGate
import app.unchuko.lock.LockStatus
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

    /** Toggled off and on to fake a process restart (the stores survive, all composition state is lost). */
    private var running by mutableStateOf(true)
    private var launchedByLink by mutableStateOf(false)
    private var lockStatus by mutableStateOf(LockStatus.Unlocked)

    /** The real host + Make it yours on fake stores, behind the real lock gate; the shell is a marker. */
    private fun show(
        store: FakeDownloadsStore,
        reduced: Boolean = true,
        update: suspend ((DownloadSettings) -> DownloadSettings) -> Unit = store.update,
        shell: @Composable () -> Unit = { Text("SHELL") },
    ) {
        compose.setContent {
            UnchukoTheme(reducedMotion = reduced) {
                val settings by store.flow.collectAsState()
                if (running) {
                    LockGate(lockStatus, lockScreen = { Text("LOCK") }) {
                        OnboardingHost(
                            settings = settings,
                            update = update,
                            launchedByLink = launchedByLink,
                            makeItYours = { onDone, onBack, keepOnSkip ->
                                MakeItYoursScreen(onDone, onBack, appearance, keepCurrentOnSkip = keepOnSkip)
                            },
                            shell = shell,
                        )
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    /** The shell with the real spotlight tips over all four targets (as Home would show them). */
    private fun tipsShell(store: FakeDownloadsStore): @Composable () -> Unit = {
        Column {
            Text("SHELL")
            OnboardingTips(store.tips(), allowed = true, requestPermissions = {}, permissions = emptyArray()) {
                Column(Modifier.fillMaxSize()) {
                    ALL_TIP_TARGETS.forEach { Box(Modifier.size(80.dp).spotlightTarget(it)) { Text(it) } }
                }
            }
        }
    }

    private fun restart() {
        running = false
        compose.waitForIdle()
        running = true
        compose.waitForIdle()
    }

    private val firstTip = "Paste or share a link here."
    private val upgrader = DownloadSettings(onboarded = true)

    @Test
    fun stageFollowsSavedProgress() {
        assertEquals(OnboardingStage.Welcome, onboardingStage(DownloadSettings()))
        assertEquals(OnboardingStage.MakeItYours,
            onboardingStage(DownloadSettings(onboardingStep = DownloadSettings.STEP_APPEARANCE)))
        // An unknown stored value never leaves a blank screen.
        assertEquals(OnboardingStage.Welcome, onboardingStage(DownloadSettings(onboardingStep = "bogus")))
        // Onboarded before Make it yours existed: it is offered once, except on a share/deep-link launch.
        assertEquals(OnboardingStage.MakeItYoursUpdate, onboardingStage(DownloadSettings(onboarded = true)))
        assertEquals(OnboardingStage.Shell, onboardingStage(DownloadSettings(onboarded = true), launchedByLink = true))
        assertEquals(OnboardingStage.Shell,
            onboardingStage(DownloadSettings(onboarded = true, appearanceOffered = true)))
        assertEquals(OnboardingStage.Shell, onboardingStage(DownloadSettings(onboarded = true,
            appearanceOffered = true, onboardingStep = DownloadSettings.STEP_APPEARANCE)))
        // A deep link never skips the first-run screens.
        assertEquals(OnboardingStage.Welcome, onboardingStage(DownloadSettings(), launchedByLink = true))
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
        assertTrue(store.flow.value.appearanceOffered)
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
        assertTrue(store.flow.value.appearanceOffered)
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
    fun newInstallUnchanged() {
        val store = FakeDownloadsStore()
        show(store, shell = tipsShell(store))
        compose.onNodeWithText("Welcome to Unchuko").assertExists()
        compose.onNodeWithText("Get Started").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Make it yours").assertExists()
        compose.onNodeWithText("Continue").performClick()
        compose.waitForIdle()
        assertTrue(store.flow.value.onboarded)
        assertTrue(store.flow.value.appearanceOffered)
        compose.onNodeWithText(firstTip).assertExists()
        // Next start: Make it yours is not offered a second time.
        restart()
        compose.onNodeWithText("Make it yours").assertDoesNotExist()
        compose.onNodeWithText("SHELL").assertExists()
    }

    @Test
    fun upgradingUserSeesMakeItYoursOnceThenTips() {
        val store = FakeDownloadsStore(upgrader)
        show(store, shell = tipsShell(store))
        compose.onNodeWithText("Make it yours").assertExists()
        compose.onNodeWithText("Welcome to Unchuko").assertDoesNotExist()
        compose.onNodeWithText(firstTip).assertDoesNotExist()

        compose.onNodeWithText("Continue").performClick()
        compose.waitForIdle()
        assertTrue(store.flow.value.appearanceOffered)
        compose.onNodeWithText("Make it yours").assertDoesNotExist()
        compose.onNodeWithText(firstTip).assertExists()
        compose.onNodeWithText("Skip").performClick()
        compose.waitForIdle()
        assertTrue(store.flow.value.tipsDone)

        restart()
        compose.onNodeWithText("Make it yours").assertDoesNotExist()
        compose.onNodeWithText(firstTip).assertDoesNotExist()
        compose.onNodeWithText("SHELL").assertExists()
    }

    private val customised = ThemeSettings(
        mode = ThemeMode.Dark, accent = Accent.Preset(AccentPreset.Blue), appIcon = AppIcon.Mono.key,
    )

    @Test
    fun upgradePreselectsCurrentSettings() {
        theme.value = customised
        show(FakeDownloadsStore(upgrader))
        compose.onNodeWithTag(MAKE_IT_YOURS_PREVIEW)
            .assert(hasContentDescription("Preview: Dark theme, Blue accent, Mono icon"))
        compose.onNodeWithTag(iconTileTag(AppIcon.Mono)).performScrollTo().assertIsSelected()
        // Opening the screen writes nothing.
        assertEquals(customised, theme.value)
    }

    @Test
    fun upgradeSkipKeepsCurrentSettings() {
        theme.value = customised
        val store = FakeDownloadsStore(upgrader)
        show(store)
        compose.onNodeWithText("Skip").performClick()
        compose.waitForIdle()
        assertTrue(store.flow.value.appearanceOffered)
        compose.onNodeWithText("SHELL").assertExists()
        // Their theme, accent and icon stay; no icon notice, so no launcher switch is pending.
        assertEquals(customised, theme.value)
        assertNull(appearance.iconNotice.value)
    }

    @Test
    fun upgradeBackActsAsSkip() {
        theme.value = customised
        val store = FakeDownloadsStore(upgrader)
        show(store)
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
        // No Welcome to go back to: Back keeps the settings and goes Home.
        compose.onNodeWithText("SHELL").assertExists()
        compose.onNodeWithText("Welcome to Unchuko").assertDoesNotExist()
        assertTrue(store.flow.value.appearanceOffered)
        assertEquals(DownloadSettings.STEP_WELCOME, store.flow.value.onboardingStep)
        assertEquals(customised, theme.value)
    }

    @Test
    fun upgradeResumesAfterRestart() {
        // Process died on Make it yours: shown again until Continue or Skip.
        val store = FakeDownloadsStore(upgrader)
        show(store)
        compose.onNodeWithText("Make it yours").assertExists()
        restart()
        compose.onNodeWithText("Make it yours").assertExists()
        compose.onNodeWithText("SHELL").assertDoesNotExist()
        assertFalse(store.flow.value.appearanceOffered)
    }

    @Test
    fun upgradeNotOnDeepLinkLaunch() {
        val store = FakeDownloadsStore(upgrader)
        launchedByLink = true
        show(store)
        compose.onNodeWithText("SHELL").assertExists()
        compose.onNodeWithText("Make it yours").assertDoesNotExist()
        assertFalse(store.flow.value.appearanceOffered)
        // The next normal launch offers it.
        launchedByLink = false
        restart()
        compose.onNodeWithText("Make it yours").assertExists()
    }

    @Test
    fun userWithTipsDoneSeesMakeItYoursButNotTips() {
        val store = FakeDownloadsStore(DownloadSettings(onboarded = true, tipsDone = true))
        show(store, shell = tipsShell(store))
        compose.onNodeWithText("Make it yours").assertExists()
        compose.onNodeWithText("Continue").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("SHELL").assertExists()
        compose.onNodeWithText(firstTip).assertDoesNotExist()
        assertTrue(store.flow.value.tipsDone)
        assertTrue(store.flow.value.appearanceOffered)
    }

    @Test
    fun upgradeNeverBeforeUnlock() {
        lockStatus = LockStatus.Locked
        val store = FakeDownloadsStore(upgrader)
        show(store)
        compose.onNodeWithText("LOCK").assertExists()
        // Not composed at all behind the lock (not merely covered).
        compose.onNodeWithText("Make it yours", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithText("Skip", useUnmergedTree = true).assertDoesNotExist()
        lockStatus = LockStatus.Unlocked
        compose.waitForIdle()
        compose.onNodeWithText("Make it yours").assertExists()
        assertFalse(store.flow.value.appearanceOffered)
    }

    @Test
    fun upgradeFailedWriteFallsThroughToHome() {
        val store = FakeDownloadsStore(upgrader)
        show(store, update = { throw java.io.IOException("disk full") })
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
