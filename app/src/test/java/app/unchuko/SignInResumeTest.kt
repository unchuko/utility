package app.unchuko

import android.app.Application
import android.content.Context
import android.content.Intent
import androidx.compose.material3.Text
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import androidx.test.core.app.ApplicationProvider
import app.unchuko.data.vault.CookieVault
import app.unchuko.download.TestKeyProvider
import app.unchuko.engine.DownloadErrorKind
import app.unchuko.engine.EngineFailure
import app.unchuko.engine.FakeMediaEngine
import app.unchuko.engine.MediaEngine
import app.unchuko.engine.model.MediaInfo
import app.unchuko.login.SignInFollowUp
import app.unchuko.nav.Login
import app.unchuko.nav.Tabs
import app.unchuko.nav.parseExternalRoute
import app.unchuko.sheet.CookieSource
import app.unchuko.sheet.FormatSheetViewModel
import app.unchuko.sheet.InMemoryPresetDao
import app.unchuko.sheet.PresetResolver
import app.unchuko.sheet.RecordingEnqueuer
import app.unchuko.sheet.sampleInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** Share sheet "Sign in to {site}" → Login route → back to the same link's sheet, re-fetched with the new cookies. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class SignInResumeTest {
    @get:Rule
    val compose = createComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val dispatcher = UnconfinedTestDispatcher()
    private val link = "https://www.facebook.com/watch/?v=123&x=1"

    @Before fun setUp() = Dispatchers.setMain(dispatcher)
    @After fun tearDown() = Dispatchers.resetMain()

    @Test
    fun signInFromShareSheetReturnsToSameLinkAndRefetches() = runTest {
        val dir = kotlin.io.path.createTempDirectory("resume").toFile()
        try {
            val vault = CookieVault(File(dir, "vault"), TestKeyProvider())
            val cookiesSeen = mutableListOf<String?>()
            // A private video: needs the site's cookies.
            val engine = object : MediaEngine by FakeMediaEngine() {
                override suspend fun fetchInfo(url: String, cookiesPath: String?): MediaInfo {
                    cookiesSeen += cookiesPath
                    if (cookiesPath == null) throw EngineFailure(DownloadErrorKind.NeedsLogin, "login required")
                    return sampleInfo(url)
                }
            }
            fun sheetVm() = FormatSheetViewModel(
                engine, PresetResolver(InMemoryPresetDao()) { 1L }, RecordingEnqueuer(), freeSpace = { Long.MAX_VALUE },
                cookies = CookieSource(vault, File(dir, "tmp").apply { mkdirs() }), io = dispatcher,
            )

            // 1. Shared text → sheet → NeedsLogin.
            val shared = "Look at this $link"
            val first = sheetVm()
            first.load(shared)
            assertEquals(DownloadErrorKind.NeedsLogin, first.state.value.error)

            // 2. "Sign in to Facebook": MainActivity on the Login route, carrying the link.
            val toMain = signInIntent(context, "facebook.com", shared)
            val route = parseExternalRoute(
                toMain.getStringExtra(MainActivity.EXTRA_ROUTE), toMain.getStringExtra(MainActivity.EXTRA_RESUME_URL),
            )
            assertEquals(Login("facebook.com", resumeUrl = link), route)

            // 3. "Done" saved the cookies → the follow-up reopens the sheet for the same link.
            vault.put("facebook.com", ".facebook.com\tTRUE\t/\tTRUE\t0\tc_user\tsecret")
            val opened = mutableListOf<Intent>()
            SignInFollowUp(route as Login, openSheet = { opened += formatSheetIntent(context, it, afterSignIn = true) }, retryDownload = {})
                .onSignedIn()
            val reopen = opened.single()
            assertEquals(ShareActivity::class.java.name, reopen.component?.className)
            assertEquals(Intent.ACTION_SEND, reopen.action)
            assertEquals(link, reopen.getStringExtra(Intent.EXTRA_TEXT))
            assertTrue(reopen.getBooleanExtra(ShareActivity.EXTRA_AFTER_SIGN_IN, false))

            // 4. The reopened sheet re-fetches with the new cookies and shows the formats.
            val second = sheetVm()
            second.load(reopen.getStringExtra(Intent.EXTRA_TEXT)!!, reopen.getBooleanExtra(ShareActivity.EXTRA_AFTER_SIGN_IN, false))
            assertNull(second.state.value.error)
            assertEquals(link, second.state.value.info?.url)
            assertEquals(2, cookiesSeen.size)
            assertNull(cookiesSeen[0])
            assertTrue(cookiesSeen[1] != null)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun backFromSignInClosesCleanly() {
        // Back / Close on the login screen go through onClose: the follow-up never runs, nothing reopens or retries.
        var actions = 0
        SignInFollowUp(Login("facebook.com", resumeUrl = link), openSheet = { actions++ }, retryDownload = { actions++ })
        assertEquals(0, actions)
        // Sign-in that wasn't started from a sheet or a download (Settings → Signed-in sites) does nothing more.
        SignInFollowUp(Login("facebook.com"), openSheet = { actions++ }, retryDownload = { actions++ }).onSignedIn()
        assertEquals(0, actions)
        // A plain share intent is not marked as following a sign-in.
        assertFalse(formatSheetIntent(context, link).hasExtra(ShareActivity.EXTRA_AFTER_SIGN_IN))
    }

    @Test
    fun noDuplicateSheetWhenSignInCompletesTwice() {
        val opened = mutableListOf<String>()
        val followUp = SignInFollowUp(Login("facebook.com", resumeUrl = link), openSheet = { opened += it }, retryDownload = {})
        followUp.onSignedIn()
        followUp.onSignedIn()
        assertEquals(listOf(link), opened)
    }

    @Test
    fun signInIntentWithoutALinkHasNoResumeUrl() {
        val toMain = signInIntent(context, "facebook.com", "no link here")
        assertFalse(toMain.hasExtra(MainActivity.EXTRA_RESUME_URL))
        assertEquals(Login("facebook.com"), parseExternalRoute(toMain.getStringExtra(MainActivity.EXTRA_ROUTE), null))
    }

    @Test
    fun overLongLinkSignsInWithoutResumeLikeRoutes() {
        val long = "https://www.facebook.com/x/" + "a".repeat(app.unchuko.nav.MAX_RESUME_URL)
        val toMain = signInIntent(context, "facebook.com", "see $long")
        assertFalse(toMain.hasExtra(MainActivity.EXTRA_RESUME_URL))
        assertEquals(Login("facebook.com"), parseExternalRoute(toMain.getStringExtra(MainActivity.EXTRA_ROUTE), long))
        // At the limit it still resumes.
        val atLimit = "https://www.facebook.com/" + "a".repeat(app.unchuko.nav.MAX_RESUME_URL - 25)
        assertEquals(app.unchuko.nav.MAX_RESUME_URL, atLimit.length)
        assertEquals(atLimit, signInIntent(context, "facebook.com", atLimit).getStringExtra(MainActivity.EXTRA_RESUME_URL))
    }

    @Test
    fun urlSurvivesRecreation() {
        // The link is a Login route arg: it is in the saved back stack, so rotation / process death keep it.
        val tester = StateRestorationTester(compose)
        lateinit var nav: NavHostController
        tester.setContent {
            nav = rememberNavController()
            NavHost(nav, startDestination = Tabs) {
                composable<Tabs> { Text("tabs") }
                composable<Login> {
                    val r = it.toRoute<Login>()
                    Text("${r.domain}|${r.resumeUrl}|${r.retryTaskId}")
                }
            }
        }
        compose.runOnIdle { nav.navigate(Login("facebook.com", resumeUrl = link)) }
        compose.onNodeWithText("facebook.com|$link|0").assertIsDisplayed()

        tester.emulateSavedInstanceStateRestore()

        compose.onNodeWithText("facebook.com|$link|0").assertIsDisplayed()
        compose.runOnIdle { nav.navigate(Login("x.com", retryTaskId = 42L)) }
        tester.emulateSavedInstanceStateRestore()
        compose.onNodeWithText("x.com|null|42").assertIsDisplayed()
    }
}
