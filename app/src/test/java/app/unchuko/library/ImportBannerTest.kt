package app.unchuko.library

import android.app.Application
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.app.ActivityOptionsCompat
import androidx.test.core.app.ApplicationProvider
import app.unchuko.data.entities.MediaKind
import app.unchuko.design.UnchukoTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class ImportBannerTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val launched = mutableListOf<Any?>()
    private val registry = object : ActivityResultRegistry() {
        override fun <I, O> onLaunch(
            requestCode: Int,
            contract: ActivityResultContract<I, O>,
            input: I,
            options: ActivityOptionsCompat?,
        ) {
            launched += input
        }
    }
    private val registryOwner = object : ActivityResultRegistryOwner {
        override val activityResultRegistry: ActivityResultRegistry = registry
    }
    private val kind = mutableStateOf(MediaKind.Video)
    private lateinit var importer: LibraryImporter

    private fun prefs() = context.getSharedPreferences("unchuko_prefs", Context.MODE_PRIVATE)

    @Before
    fun clearPrefs() = prefs().edit().clear().commit().let { }

    @After
    fun tearDown() = stopKoin()

    private fun show(dao: FakeLibraryDao = FakeLibraryDao(), start: MediaKind = MediaKind.Video) {
        importer = LibraryImporter(context, dao, scope = CoroutineScope(Dispatchers.Unconfined))
        startKoin { modules(module { single { importer } }) }
        kind.value = start
        compose.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides registryOwner) {
                UnchukoTheme { ImportBanner(kind.value) }
            }
        }
    }

    private fun lastDocId() = DocumentsContract.getDocumentId(launched.last() as Uri)

    @Test
    fun musicBannerShowsAfterVideosImported() {
        show(FakeLibraryDao(listOf(libraryItem(1, "youtube.com"))), start = MediaKind.Audio)
        compose.onNodeWithText(MUSIC_COPY).assertIsDisplayed()
        kind.value = MediaKind.Video
        compose.onNodeWithText(VIDEO_COPY).assertDoesNotExist()
    }

    @Test
    fun dismissingVideosDoesNotHideMusic() {
        show()
        compose.onNodeWithText("Not now").performClick()
        compose.onNodeWithText(VIDEO_COPY).assertDoesNotExist()
        kind.value = MediaKind.Audio
        compose.onNodeWithText(MUSIC_COPY).assertIsDisplayed()
        assertTrue(importer.bannerDismissed(MediaKind.Video))
        assertFalse(importer.bannerDismissed(MediaKind.Audio))
    }

    @Test
    fun musicBannerOpensMusicFolder() {
        show(start = MediaKind.Audio)
        compose.onNodeWithText("Import").performClick()
        assertEquals("primary:Music/Unchuko", lastDocId())
        kind.value = MediaKind.Video
        compose.onNodeWithText("Import").performClick()
        assertEquals("primary:Movies/Unchuko", lastDocId())
    }

    @Test
    fun legacyGlobalDismissOnlyHidesVideos() {
        prefs().edit().putBoolean("import_banner_dismissed", true).commit()
        show()
        compose.onNodeWithText(VIDEO_COPY).assertDoesNotExist()
        kind.value = MediaKind.Audio
        compose.onNodeWithText(MUSIC_COPY).assertIsDisplayed()
    }

    @Test
    fun bannerHiddenWhenSegmentHasItems() {
        show(FakeLibraryDao(listOf(libraryItem(1, "youtube.com", kind = MediaKind.Audio))), start = MediaKind.Audio)
        compose.onNodeWithText(MUSIC_COPY).assertDoesNotExist()
        kind.value = MediaKind.Video
        compose.onNodeWithText(VIDEO_COPY).assertIsDisplayed()
    }

    @Test
    fun finishedHintOpensMusicPicker() {
        show(FakeLibraryDao(listOf(libraryItem(1, "youtube.com"))))
        compose.runOnIdle {
            importer.showState(ImportState.Finished(3, 0, 0, "Also import Music/Unchuko", next = MediaKind.Audio))
        }
        compose.onNodeWithText("Imported 3 items").assertIsDisplayed()
        compose.onNodeWithText("Also import Music/Unchuko").performClick()
        assertEquals("primary:Music/Unchuko", lastDocId())
    }

    @Test
    fun importDismissesOnlyThePickedKind() {
        importer = LibraryImporter(context, FakeLibraryDao(), scope = CoroutineScope(Dispatchers.Unconfined))
        importer.start(Uri.parse("content://com.android.externalstorage.documents/tree/primary%3AMusic%2FUnchuko"),
            MediaKind.Audio)
        assertTrue(importer.bannerDismissed(MediaKind.Audio))
        assertFalse(importer.bannerDismissed(MediaKind.Video))
    }

    private companion object {
        const val VIDEO_COPY = "Found earlier downloads? Import them"
        const val MUSIC_COPY = "Bring your music back: import Music/Unchuko"
    }
}
