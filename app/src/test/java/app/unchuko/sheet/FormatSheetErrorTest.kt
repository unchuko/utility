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
    fun noDetailNoSection() {
        show(SheetState(loading = false, error = DownloadErrorKind.Unsupported))
        compose.onNodeWithText("Technical details").assertDoesNotExist()
    }
}
