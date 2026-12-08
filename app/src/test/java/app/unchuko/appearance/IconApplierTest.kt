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
    private val applier = IconApplier(
        switcher = { switched += it; enabled = it },
        enabledAlias = { enabled },
        savedIcon = { saved },
    )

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
    fun lastChoiceWins() = runTest {
        saved = AppIcon.Mono
        saved = AppIcon.Sunset
        assertTrue(applier.applyIfPending())
        assertFalse(applier.applyIfPending()) // a second stop changes nothing
        assertEquals(listOf(AppIcon.Sunset), switched)
    }

    @Test
    fun unknownLauncherStateIsRepaired() = runTest {
        enabled = null // none or several aliases enabled
        assertTrue(applier.applyIfPending())
        assertEquals(listOf(AppIcon.Light), switched)
    }

    @Test
    fun pendingIconAppliedAtStartup() = runTest(UnconfinedTestDispatcher()) {
        // Picked Sunset, then the process died before ON_STOP: the alias is still Light.
        saved = AppIcon.Sunset
        val registry = LifecycleRegistry.createUnsafe(object : LifecycleOwner {
            override val lifecycle: Lifecycle get() = throw UnsupportedOperationException()
        })
        registry.currentState = Lifecycle.State.CREATED
        applier.register(registry, backgroundScope)
        assertEquals(listOf(AppIcon.Sunset), switched)
    }

    @Test
    fun switchesOnlyWhenTheAppStops() = runTest(UnconfinedTestDispatcher()) {
        val registry = LifecycleRegistry.createUnsafe(object : LifecycleOwner {
            override val lifecycle: Lifecycle get() = throw UnsupportedOperationException()
        })
        registry.currentState = Lifecycle.State.RESUMED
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
