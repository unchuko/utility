package app.unchuko.appearance

import app.unchuko.data.settings.ThemeSettings
import app.unchuko.design.Accent
import app.unchuko.design.AccentPreset
import app.unchuko.design.ThemeMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AppearanceViewModelTest {
    private val dispatcher = UnconfinedTestDispatcher()

    @Before fun setUp() = Dispatchers.setMain(dispatcher)
    @After fun tearDown() = Dispatchers.resetMain()

    private val store = MutableStateFlow(ThemeSettings())
    private var launcherIcon: AppIcon? = AppIcon.Light
    // Lazy: viewModelScope binds Dispatchers.Main on creation, which must be after setMain.
    private val vm by lazy {
        AppearanceViewModel(
            theme = store,
            update = { transform -> store.value = transform(store.value) },
            enabledIcon = { launcherIcon },
        )
    }

    @Test
    fun selectingPresetUpdatesTheme() = runTest(dispatcher) {
        backgroundScope.launch { vm.state.collect {} }

        vm.selectPreset(AccentPreset.Orange)
        vm.selectMode(ThemeMode.PureBlack)
        vm.setHighContrast(true)
        vm.setTintFromArtwork(false)

        assertEquals(Accent.Preset(AccentPreset.Orange), store.value.accent)
        assertEquals(ThemeMode.PureBlack, store.value.mode)
        assertTrue(store.value.highContrast)
        assertFalse(store.value.tintFromArtwork)
        // The screen (live preview) reads the same stored settings.
        assertEquals(store.value, vm.state.value)
    }

    @Test
    fun customHexRejectsInvalid() = runTest(dispatcher) {
        assertFalse(vm.applyCustomHex("#12345"))
        assertEquals("Enter a color like #FF6B5B", vm.hexError.value)
        assertEquals(Accent.Preset(AccentPreset.Iris), store.value.accent) // not saved

        assertFalse(vm.applyCustomHex("FF6B5B")) // needs the #
        assertFalse(vm.applyCustomHex("#GG6B5B"))
        assertFalse(vm.applyCustomHex("#FF6B5B00"))
        assertEquals(Accent.Preset(AccentPreset.Iris), store.value.accent)

        assertTrue(vm.applyCustomHex("#FF6B5B"))
        assertNull(vm.hexError.value)
        assertEquals(Accent.Custom(0xFFFF6B5B), store.value.accent)

        assertTrue(vm.applyCustomHex("#ff6b5c")) // case-insensitive
        assertEquals(Accent.Custom(0xFFFF6B5C), store.value.accent)
    }

    @Test
    fun hueSliderProducesHex() {
        assertEquals("#FF0000", hueToHex(0f))
        assertEquals("#00FF00", hueToHex(120f))
        assertEquals("#0000FF", hueToHex(240f))
        assertEquals(0xFFFF6B5BL, parseHex("#ff6b5b"))
        assertNull(parseHex("#12345"))
    }

    @Test
    fun selectIconSavesWithoutSwitching() = runTest(dispatcher) {
        // The view model has no switcher at all: the alias only changes in IconApplier, after the app is left.
        assertNull(vm.iconNotice.value)
        vm.selectIcon(AppIcon.Mono)
        assertEquals("mono", store.value.appIcon)
        assertEquals("Your new icon will appear on your home screen after you leave the app.", vm.iconNotice.value)
        vm.dismissIconNotice()
        assertNull(vm.iconNotice.value)
        assertEquals(AppIcon.Light, AppIcon.fromKey("unknown"))
        assertEquals(AppIcon.Light, AppIcon.fromKey("default"))
    }

    @Test
    fun noNoticeWhenPickingTheIconTheLauncherStillShows() = runTest(dispatcher) {
        backgroundScope.launch { vm.state.collect {} }
        vm.selectIcon(AppIcon.Sunset)
        assertEquals("Your new icon will appear on your home screen after you leave the app.", vm.iconNotice.value)
        vm.selectIcon(AppIcon.Light) // back to the still-enabled alias before leaving
        assertEquals("light", store.value.appIcon)
        assertNull(vm.iconNotice.value)
    }

    @Test
    fun repickingTheCurrentIconIsANoop() = runTest(dispatcher) {
        vm.selectIcon(AppIcon.Light)
        assertEquals("light", store.value.appIcon)
        assertNull(vm.iconNotice.value)
    }
}
