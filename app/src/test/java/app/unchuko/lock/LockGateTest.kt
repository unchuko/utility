package app.unchuko.lock

import android.app.Application
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import app.unchuko.design.UnchukoTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** F10: unlock fades the lock screen out (150 ms); locking stays instant; content never shows before unlock. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class LockGateTest {
    @get:Rule
    val compose = createComposeRule()

    private var status by mutableStateOf(LockStatus.Locked)

    /** Applies the change like a real state update, then runs one frame. */
    private fun moveTo(s: LockStatus) {
        compose.runOnIdle { status = s }
        Snapshot.sendApplyNotifications()
        compose.mainClock.advanceTimeByFrame()
    }

    /** The lock layer's drawn alpha (exposed for tests through [LockOverlayAlpha]). */
    private fun overlayAlpha(): Float =
        compose.onNodeWithTag(LOCK_OVERLAY_TAG, useUnmergedTree = true).fetchSemanticsNode().config[LockOverlayAlpha]

    @Test
    fun secondUnlockFadesFromOpaqueWithoutAGap() {
        show()
        assertEquals(1f, overlayAlpha(), 0f)
        moveTo(LockStatus.Unlocked)
        compose.mainClock.advanceTimeBy(500)
        compose.onNodeWithTag(LOCK_OVERLAY_TAG, useUnmergedTree = true).assertDoesNotExist()
        moveTo(LockStatus.Locked)
        // Lock: opaque on the first frame, content hidden.
        assertEquals(1f, overlayAlpha(), 0f)
        compose.onNodeWithText("SECRET").assertDoesNotExist()
        compose.mainClock.advanceTimeBy(500)
        moveTo(LockStatus.Unlocked)
        // Second unlock starts its fade from fully opaque (no frame where the lock screen vanishes).
        assertTrue(overlayAlpha() > 0.9f)
        compose.mainClock.advanceTimeBy(500)
        compose.onNodeWithTag(LOCK_OVERLAY_TAG, useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithText("SECRET").assertExists()
    }

    private fun show(reduced: Boolean = false) {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            UnchukoTheme(reducedMotion = reduced) {
                LockGate(status, lockScreen = { Text("LOCK") }) { Text("SECRET") }
            }
        }
        compose.mainClock.advanceTimeByFrame()
    }

    @Test
    fun contentNotComposedBeforeFirstUnlock() {
        show()
        compose.onNodeWithText("LOCK").assertExists()
        compose.onNodeWithText("SECRET", useUnmergedTree = true).assertDoesNotExist()
        compose.mainClock.advanceTimeBy(1_000)
        compose.onNodeWithText("SECRET", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun unlockFadesLockScreenOut() {
        show()
        moveTo(LockStatus.Unlocked)
        // Content is revealed under the fading lock screen, which still swallows touches.
        compose.onNodeWithText("SECRET").assertExists()
        compose.onNodeWithTag(LOCK_OVERLAY_TAG, useUnmergedTree = true).assertExists()
        compose.mainClock.advanceTimeBy(300)
        compose.onNodeWithTag(LOCK_OVERLAY_TAG, useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithText("LOCK").assertDoesNotExist()
    }

    @Test
    fun unlockIsInstantWithAnimationsOff() {
        show(reduced = true)
        moveTo(LockStatus.Unlocked)
        compose.onNodeWithText("SECRET").assertExists()
        compose.onNodeWithTag(LOCK_OVERLAY_TAG, useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun lockIsInstant() {
        status = LockStatus.Unlocked
        show()
        compose.mainClock.advanceTimeBy(500)
        compose.onNodeWithText("SECRET").assertExists()
        moveTo(LockStatus.Locked)
        // Same frame: lock screen fully up, content hidden from the screen and from accessibility.
        compose.onNodeWithText("LOCK").assertExists()
        compose.onNodeWithTag(LOCK_OVERLAY_TAG, useUnmergedTree = true).assertExists()
        // Still composed (navigation state survives) but gone from what accessibility sees.
        compose.onNodeWithText("SECRET").assertDoesNotExist()
    }

    @Test
    fun relockDuringUnlockFadeIsInstant() {
        show()
        moveTo(LockStatus.Unlocked)
        compose.mainClock.advanceTimeBy(50)
        moveTo(LockStatus.Locked)
        compose.onNodeWithText("SECRET").assertDoesNotExist()
        compose.onNodeWithText("LOCK").assertExists()
        compose.mainClock.advanceTimeBy(500)
        compose.onNodeWithText("LOCK").assertExists()
    }
}
