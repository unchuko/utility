package app.unchuko.onboarding

import android.Manifest
import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import app.unchuko.data.settings.DownloadSettings
import app.unchuko.design.UnchukoTheme
import app.unchuko.design.components.spotlightTarget
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** In-memory stand-in for SettingsStore.downloads / updateDownloads (the "disk" survives a fake restart). */
class FakeDownloadsStore(initial: DownloadSettings = DownloadSettings()) {
    val flow = MutableStateFlow(initial)
    val update: suspend ((DownloadSettings) -> DownloadSettings) -> Unit = { t -> flow.update(t) }
    fun tips() = TipsController(flow, update)
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class TipsControllerTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun tipsOnlyForOnboardedUsersUntilDone() = runTest {
        assertFalse(FakeDownloadsStore(DownloadSettings(onboarded = false)).tips().shouldShowTips.first())
        val store = FakeDownloadsStore(DownloadSettings(onboarded = true))
        assertTrue(store.tips().shouldShowTips.first())
        store.tips().markDone()
        assertFalse(store.tips().shouldShowTips.first())
    }

    @Test
    fun showTipsAgainReplays() = runTest {
        val store = FakeDownloadsStore(DownloadSettings(onboarded = true, tipsDone = true))
        val tips = store.tips()
        assertFalse(tips.shouldShowTips.first())
        tips.replay()
        assertTrue(tips.shouldShowTips.first())
        // Replay touches nothing else.
        assertEquals(DownloadSettings(onboarded = true, tipsDone = false), store.flow.value)
    }

    @Test
    fun tipCopyIsVerbatimWithPermissionReasonOnLastStep() {
        val steps = tipSteps(askNotifications = true)
        assertEquals(listOf(TIP_HOME_PASTE, TIP_LIBRARY, TIP_DOWNLOADS, TIP_SETTINGS), steps.map { it.targetId })
        assertEquals("Paste or share a link here.", steps[0].text)
        assertEquals("Your downloads live here.", steps[1].text)
        assertEquals("Track progress and failures here.", steps[2].text)
        assertEquals("Themes, Wi-Fi only and more.\n\nGet a notification when a download finishes.", steps[3].text)
        assertEquals("Themes, Wi-Fi only and more.", tipSteps(askNotifications = false)[3].text)
    }

    private fun targets(ids: List<String>): @Composable () -> Unit = {
        Column(Modifier.fillMaxSize()) {
            ids.forEach { Box(Modifier.size(80.dp).spotlightTarget(it)) { Text(it) } }
        }
    }

    @Test
    fun tipsSkipMissingTargets() {
        val store = FakeDownloadsStore(DownloadSettings(onboarded = true))
        val tips = store.tips()
        // Home's field and the Downloads tab aren't laid out (e.g. large font pushed them away).
        compose.setContent {
            UnchukoTheme(reducedMotion = true) {
                OnboardingTips(tips, allowed = true, requestPermissions = {}, permissions = emptyArray()) {
                    targets(listOf(TIP_LIBRARY, TIP_SETTINGS))()
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("Your downloads live here.").assertExists()
        compose.onNodeWithText("Next").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Themes, Wi-Fi only and more.").assertExists()
        compose.onNodeWithText("Done").performClick()
        compose.waitForIdle()
        assertTrue(store.flow.value.tipsDone)
    }

    @Test
    fun existingUserSeesTipsOnceOnly() {
        // A 1.1.0 user: onboarded, tips never seen (Make it yours already offered, see OnboardingFlowTest).
        val store = FakeDownloadsStore(DownloadSettings(onboarded = true, appearanceOffered = true))
        assertEquals(OnboardingStage.Shell, onboardingStage(store.flow.value))
        var running by mutableStateOf(true)
        compose.setContent {
            UnchukoTheme(reducedMotion = true) {
                // Each "launch" builds a new controller on the same stored settings.
                if (running) {
                    OnboardingTips(store.tips(), allowed = true, requestPermissions = {}, permissions = emptyArray()) {
                        targets(ALL_TIP_TARGETS)()
                    }
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("Paste or share a link here.").assertExists()
        compose.onNodeWithText("Skip").performClick()
        compose.waitForIdle()
        assertTrue(store.flow.value.tipsDone)
        // Next start: no tips.
        running = false
        compose.waitForIdle()
        running = true
        compose.waitForIdle()
        compose.onNodeWithText("Paste or share a link here.").assertDoesNotExist()
        compose.onNodeWithText("Skip").assertDoesNotExist()
        assertEquals(OnboardingStage.Shell, onboardingStage(store.flow.value))
    }

    @Test
    fun tipsResumeAfterRestart() {
        val store = FakeDownloadsStore(DownloadSettings(onboarded = true))
        var running by mutableStateOf(true)
        compose.setContent {
            UnchukoTheme(reducedMotion = true) {
                if (running) {
                    OnboardingTips(store.tips(), allowed = true, requestPermissions = {}, permissions = emptyArray()) {
                        targets(ALL_TIP_TARGETS)()
                    }
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("Next").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Your downloads live here.").assertExists()
        // Killed mid-tips: nothing was marked done, so the next start runs them again from step 1.
        running = false
        compose.waitForIdle()
        assertFalse(store.flow.value.tipsDone)
        running = true
        compose.waitForIdle()
        compose.onNodeWithText("Paste or share a link here.").assertExists()
    }

    @Test
    fun tipsWaitWhileNotAllowed() {
        // Not on the Home tab, locked, or opened by a deep link: no overlay; it appears once allowed.
        val store = FakeDownloadsStore(DownloadSettings(onboarded = true))
        var allowed by mutableStateOf(false)
        compose.setContent {
            UnchukoTheme(reducedMotion = true) {
                OnboardingTips(store.tips(), allowed = allowed, requestPermissions = {}, permissions = emptyArray()) {
                    targets(ALL_TIP_TARGETS)()
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("Paste or share a link here.").assertDoesNotExist()
        allowed = true
        compose.waitForIdle()
        compose.onNodeWithText("Paste or share a link here.").assertExists()
    }

    @Test
    fun permissionAskedAfterTips() {
        val store = FakeDownloadsStore(DownloadSettings(onboarded = true))
        val requested = mutableListOf<List<String>>()
        compose.setContent {
            UnchukoTheme(reducedMotion = true) {
                OnboardingTips(
                    store.tips(),
                    allowed = true,
                    requestPermissions = { requested += it.toList() },
                    permissions = onboardingPermissions(33),
                ) { targets(ALL_TIP_TARGETS)() }
            }
        }
        compose.waitForIdle()
        assertTrue(requested.isEmpty())
        repeat(3) {
            compose.onNodeWithText("Next").performClick()
            compose.waitForIdle()
        }
        compose.onNodeWithText("Get a notification when a download finishes.", substring = true).assertExists()
        assertTrue(requested.isEmpty())
        compose.onNodeWithText("Done").performClick()
        compose.waitForIdle()
        assertTrue(store.flow.value.tipsDone)
        assertEquals(listOf(listOf(Manifest.permission.POST_NOTIFICATIONS)), requested)
    }

    @Test
    fun skippingTipsStillAsksPermission() {
        val store = FakeDownloadsStore(DownloadSettings(onboarded = true))
        val requested = mutableListOf<List<String>>()
        compose.setContent {
            UnchukoTheme(reducedMotion = true) {
                OnboardingTips(store.tips(), allowed = true, requestPermissions = { requested += it.toList() },
                    permissions = onboardingPermissions(33)) { targets(ALL_TIP_TARGETS)() }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("Skip").performClick()
        compose.waitForIdle()
        assertTrue(store.flow.value.tipsDone)
        assertEquals(1, requested.size)
    }

    @Test
    fun replayedTipsNeverAskPermissions() = runTest {
        // Show tips again: the tips only, no reason line and no second permission prompt.
        val store = FakeDownloadsStore(DownloadSettings(onboarded = true, tipsDone = true))
        val tips = store.tips()
        tips.replay()
        val requested = mutableListOf<List<String>>()
        compose.setContent {
            UnchukoTheme(reducedMotion = true) {
                OnboardingTips(tips, allowed = true, requestPermissions = { requested += it.toList() },
                    permissions = onboardingPermissions(33)) { targets(ALL_TIP_TARGETS)() }
            }
        }
        compose.waitForIdle()
        repeat(3) {
            compose.onNodeWithText("Next").performClick()
            compose.waitForIdle()
        }
        compose.onNodeWithText("Themes, Wi-Fi only and more.").assertExists()
        compose.onNodeWithText(PERMISSION_REASON, substring = true).assertDoesNotExist()
        compose.onNodeWithText("Done").performClick()
        compose.waitForIdle()
        assertTrue(store.flow.value.tipsDone)
        assertTrue(requested.isEmpty())
    }

    @Test
    fun failedWritesDontCrash() = runTest {
        val broken = TipsController(MutableStateFlow(DownloadSettings(onboarded = true))) {
            throw java.io.IOException("disk full")
        }
        val requested = mutableListOf<List<String>>()
        // Finishing still asks the permissions; replay just does nothing.
        broken.finish(onboardingPermissions(33)) { requested += it.toList() }
        broken.replay()
        assertEquals(1, requested.size)
    }
}
