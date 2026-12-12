package app.unchuko.sheet

import android.app.Application
import android.content.ClipboardManager
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import app.unchuko.design.UnchukoTheme
import app.unchuko.engine.DownloadErrorKind
import app.unchuko.engine.FakeMediaEngine
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class FormatSheetErrorTest {
    @get:Rule
    val compose = createComposeRule()

    private val vm = FormatSheetViewModel(FakeMediaEngine(), PresetResolver(InMemoryPresetDao()) { 1L }, RecordingEnqueuer(), freeSpace = { 0L })
    private val actions = SheetActions(onClose = {}, onQueued = {}, onSignIn = {}, onImportCookies = {})

    private fun show(state: SheetState) = compose.setContent {
        UnchukoTheme { ErrorContent(state.error!!, state, vm, actions) }
    }

    @Test
    fun technicalDetailsShowDetailAndCopyIt() {
        val detail = "Sent saved sign-in: yes\nERROR: [instagram] xyz: login required"
        show(SheetState(loading = false, error = DownloadErrorKind.NeedsLogin, siteKey = "instagram.com", siteName = "Instagram", errorDetail = detail))

        compose.onNodeWithText("Technical details").assertIsDisplayed()
        compose.onNodeWithText("Copy").assertDoesNotExist()

        compose.onNodeWithText("Show").performClick()

        compose.onNodeWithText(detail).assertIsDisplayed()
        compose.onNodeWithText("Copy").assertIsDisplayed().performClick()
        val clipboard = ApplicationProvider.getApplicationContext<Application>().getSystemService(ClipboardManager::class.java)
        assertEquals(detail, clipboard.primaryClip?.getItemAt(0)?.text?.toString())
    }

    @Test
    fun stillNeedsSignInLineKeepsSignInButtonWithoutRedirecting() {
        val signIns = mutableListOf<String>()
        compose.setContent {
            UnchukoTheme {
                val state = SheetState(
                    loading = false, error = DownloadErrorKind.NeedsLogin, siteKey = "facebook.com", siteName = "Facebook",
                    errorBody = app.unchuko.download.ErrorCopy.STILL_NEEDS_SIGN_IN,
                )
                ErrorContent(state.error!!, state, vm, SheetActions(onClose = {}, onQueued = {}, onSignIn = { signIns += it }, onImportCookies = {}))
            }
        }
        compose.onNodeWithText(app.unchuko.download.ErrorCopy.STILL_NEEDS_SIGN_IN).assertIsDisplayed()
        compose.waitForIdle()
        assertEquals(emptyList<String>(), signIns) // never opens sign-in by itself
        compose.onNodeWithText("Sign in to Facebook").assertIsDisplayed().performClick()
        assertEquals(listOf("facebook.com"), signIns)
        compose.onNodeWithText("Not now").assertIsDisplayed()
    }

    @Test
    fun noDetailNoSection() {
        show(SheetState(loading = false, error = DownloadErrorKind.Unsupported))
        compose.onNodeWithText("Technical details").assertDoesNotExist()
    }

    @Test
    fun drmSheetHasCloseOnly() {
        var closed = 0
        compose.setContent {
            UnchukoTheme {
                val state = SheetState(loading = false, error = DownloadErrorKind.DrmProtected, siteKey = "open.spotify.com", siteName = "Spotify")
                ErrorContent(state.error!!, state, vm, SheetActions(onClose = { closed++ }, onQueued = {}, onSignIn = {}, onImportCookies = {}))
            }
        }
        compose.onNodeWithText("Spotify is DRM-protected").assertIsDisplayed()
        compose.onNodeWithText("Its songs can't be downloaded.").assertIsDisplayed()
        compose.onNodeWithText("Try again").assertDoesNotExist()
        compose.onNodeWithText("Not now").assertDoesNotExist()
        compose.onNodeWithText("Close").assertIsDisplayed().performClick()
        assertEquals(1, closed)
    }
}
