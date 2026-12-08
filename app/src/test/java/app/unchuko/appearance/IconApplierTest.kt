package app.unchuko.appearance

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class IconApplierTest {
    private val switched = mutableListOf<AppIcon>()
    // The fake launcher: switching moves the enabled alias, like PackageManager does.
    private var enabled: AppIcon? = AppIcon.Light
    private var saved: AppIcon = AppIcon.Light
    private var elsewhere = false
    private var working = false
    private val applier = IconApplier(
        switcher = { switched += it; enabled = it },
        enabledAlias = { enabled },
        savedIcon = { saved },
        foregroundElsewhere = { elsewhere },
        busy = { working },
    )

    private fun processLifecycle(state: Lifecycle.State) = LifecycleRegistry.createUnsafe(object : LifecycleOwner {
        override val lifecycle: Lifecycle get() = throw UnsupportedOperationException()
    }).apply { currentState = state }

    private fun LifecycleRegistry.leaveAndReturn() {
        handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
        handleLifecycleEvent(Lifecycle.Event.ON_STOP)
        handleLifecycleEvent(Lifecycle.Event.ON_START)
        handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
    }

    @Test
    fun applyIfPendingSwitchesWhenSavedDiffers() = runTest {
        saved = AppIcon.Mono
        assertTrue(applier.applyIfPending())
        assertEquals(listOf(AppIcon.Mono), switched)
    }

    @Test
    fun applyIfPendingNoopWhenSame() = runTest {
        assertFalse(applier.applyIfPending())
        saved = AppIcon.Sunset
        enabled = AppIcon.Sunset
        assertFalse(applier.applyIfPending())
        assertEquals(emptyList<AppIcon>(), switched)
    }

    @Test
    fun lastChoiceWins() = runTest(UnconfinedTestDispatcher()) {
        val lifecycle = processLifecycle(Lifecycle.State.RESUMED)
        applier.register(lifecycle, backgroundScope)
        saved = AppIcon.Mono // picked, then changed before leaving
        saved = AppIcon.Sunset
        lifecycle.leaveAndReturn()
        lifecycle.leaveAndReturn() // a second stop changes nothing
        assertEquals(listOf(AppIcon.Sunset), switched)
    }

    @Test
    fun unknownLauncherStateIsRepaired() = runTest {
        enabled = null // none or several aliases enabled
        assertTrue(applier.applyIfPending())
        assertEquals(listOf(AppIcon.Light), switched)
    }

    @Test
    fun noLauncherAliasEnabledIsRepaired() = runTest {
        enabled = null
        saved = AppIcon.Mono
        assertTrue(applier.applyIfPending())
        assertEquals(listOf(AppIcon.Mono), switched)
    }

    @Test
    fun pendingIconAppliedAtNextStopNotAtStart() = runTest(UnconfinedTestDispatcher()) {
        // Picked Sunset, then the process died before ON_STOP: the alias is still Light. The next start may be
        // the user opening the app from that alias, so nothing switches until the user leaves again.
        saved = AppIcon.Sunset
        val lifecycle = processLifecycle(Lifecycle.State.CREATED)
        applier.register(lifecycle, backgroundScope)
        lifecycle.handleLifecycleEvent(Lifecycle.Event.ON_START)
        lifecycle.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        assertEquals(emptyList<AppIcon>(), switched)
        lifecycle.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
        lifecycle.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
        assertEquals(listOf(AppIcon.Sunset), switched)
    }

    @Test
    fun skipsStopWhileOtherAppIsOnTopOfOurTask() = runTest(UnconfinedTestDispatcher()) {
        val lifecycle = processLifecycle(Lifecycle.State.RESUMED)
        applier.register(lifecycle, backgroundScope)
        saved = AppIcon.Mono
        elsewhere = true // folder picker / share target / system settings in our task
        lifecycle.leaveAndReturn()
        assertEquals(emptyList<AppIcon>(), switched)
        elsewhere = false // back, then Home
        lifecycle.leaveAndReturn()
        assertEquals(listOf(AppIcon.Mono), switched)
    }

    @Test
    fun skipsStopWhilePlayingOrDownloading() = runTest(UnconfinedTestDispatcher()) {
        val lifecycle = processLifecycle(Lifecycle.State.RESUMED)
        applier.register(lifecycle, backgroundScope)
        saved = AppIcon.Sunset
        working = true // background audio, or a download Running / Queued
        lifecycle.leaveAndReturn()
        assertEquals(emptyList<AppIcon>(), switched)
        working = false
        lifecycle.leaveAndReturn()
        assertEquals(listOf(AppIcon.Sunset), switched)
    }

    @Test
    fun switchFailureIsRetriedAtNextStop() = runTest(UnconfinedTestDispatcher()) {
        var fail = true
        val flaky = IconApplier(
            switcher = { if (fail) throw SecurityException("denied"); switched += it; enabled = it },
            enabledAlias = { enabled },
            savedIcon = { saved },
            logFailure = {},
        )
        val lifecycle = processLifecycle(Lifecycle.State.RESUMED)
        flaky.register(lifecycle, backgroundScope)
        saved = AppIcon.Mono
        lifecycle.leaveAndReturn()
        fail = false
        lifecycle.leaveAndReturn()
        assertEquals(listOf(AppIcon.Mono), switched)
    }

    /** PiP guard: an activity in picture-in-picture is paused, not stopped, so ON_PAUSE must never switch. */
    @Test
    fun switchesOnlyWhenTheAppStops() = runTest(UnconfinedTestDispatcher()) {
        val registry = processLifecycle(Lifecycle.State.RESUMED)
        applier.register(registry, backgroundScope)
        saved = AppIcon.Mono // picked while in the foreground
        assertEquals(emptyList<AppIcon>(), switched)
        saved = AppIcon.Sunset
        registry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
        assertEquals(emptyList<AppIcon>(), switched)
        registry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
        assertEquals(listOf(AppIcon.Sunset), switched)
    }
}
