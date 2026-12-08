package app.unchuko.data.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import app.unchuko.design.Accent
import app.unchuko.design.AccentPreset
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class SettingsStoreTest {
    @get:Rule
    val tmpFolder = TemporaryFolder()

    private lateinit var testScope: TestScope
    private lateinit var dataStore: DataStore<Preferences>
    private lateinit var store: SettingsStore

    @Before
    fun setup() {
        testScope = TestScope(UnconfinedTestDispatcher() + Job())
        dataStore = PreferenceDataStoreFactory.create(
            scope = testScope
        ) { tmpFolder.newFile("test.preferences_pb") }
        store = SettingsStore(dataStore)
    }

    @After
    fun tearDown() {
        testScope.cancel()
    }

    @Test
    fun defaultsAreWifiOnlyAndIris() = runTest {
        val theme = store.theme.first()
        val downloads = store.downloads.first()

        // Check theme defaults
        assertTrue(theme.accent is Accent.Preset, "Expected Accent.Preset but got ${theme.accent::class.simpleName}")
        assertEquals(AccentPreset.Iris, (theme.accent as Accent.Preset).p)

        // Check download defaults
        assertTrue(downloads.wifiOnly)
    }

    @Test
    fun whileChargingDefaultsOffAndPersists() = runTest {
        assertEquals(false, store.downloads.first().whileChargingOnly)

        store.updateDownloads { it.copy(whileChargingOnly = true) }
        assertEquals(true, store.downloads.first().whileChargingOnly)
        // Another download setting written later keeps it (the update re-reads the stored value).
        store.updateDownloads { it.copy(advancedMode = true) }
        assertEquals(true, store.downloads.first().whileChargingOnly)
        assertEquals(true, SettingsStore(dataStore).downloads.first().whileChargingOnly)

        store.updateDownloads { it.copy(whileChargingOnly = false) }
        assertEquals(false, store.downloads.first().whileChargingOnly)
    }

    @Test
    fun whileChargingStoredBeforeTheResetComesBackOffOnce() = runTest {
        // Stored by a build before 1.1.0 switched the option off.
        dataStore.edit { it[booleanPreferencesKey("download_charging_only")] = true }
        assertEquals(false, store.downloads.first().whileChargingOnly)

        store.updateDownloads { it.copy(wifiOnly = false) } // any downloads write completes the reset
        assertEquals(false, store.downloads.first().whileChargingOnly)
        assertEquals(false, dataStore.data.first()[booleanPreferencesKey("download_charging_only")])

        store.updateDownloads { it.copy(whileChargingOnly = true) } // opting in again sticks
        assertEquals(true, SettingsStore(dataStore).downloads.first().whileChargingOnly)
    }

    @Test
    fun customAccentPersists() = runTest {
        val customArgb = 0xFFFF6B5BL
        store.updateTheme { it.copy(accent = Accent.Custom(customArgb)) }

        val theme = store.theme.first()
        assertTrue(theme.accent is Accent.Custom)
        assertEquals(customArgb, (theme.accent as Accent.Custom).argb)
    }

    @Test
    fun libraryViewModesDefaultAndPersistPerSegment() = runTest {
        assertEquals(LibraryViewModes(LibraryViewMode.Grid, LibraryViewMode.List), store.libraryViewModes.first())

        store.updateLibraryViewModes { it.with(1, LibraryViewMode.Grid) }
        assertEquals(LibraryViewModes(LibraryViewMode.Grid, LibraryViewMode.Grid), store.libraryViewModes.first())

        store.updateLibraryViewModes { it.with(0, LibraryViewMode.List) }
        assertEquals(LibraryViewModes(LibraryViewMode.List, LibraryViewMode.Grid), store.libraryViewModes.first())
    }
}
