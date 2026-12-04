package app.unchuko.update

import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateCheckerTest {
    @Test
    fun isNewerHandlesV() {
        assertTrue(isNewer("v1.0.1", "1.0.0"))
        assertTrue(isNewer("V2.0", "1.9.9"))
        assertTrue(isNewer("1.10.0", "v1.9.0")) // numeric, not lexical
        assertFalse(isNewer("v1.0.0", "1.0.1"))
    }

    @Test
    fun notNewerWhenEqual() {
        assertFalse(isNewer("v1.0.0", "1.0.0"))
        assertFalse(isNewer("1.0", "1.0.0"))
        assertFalse(isNewer("v1.0.0", "v1.0.0"))
        assertFalse(isNewer("1.0.0-beta", "1.0.0"))
    }

    @Test
    fun parsesLatestJson() = runTest {
        MockWebServer().use { server ->
            server.enqueue(
                MockResponse().setBody(
                    """{"tag_name":"v1.2.0","name":"Unchuko 1.2.0",
                       "html_url":"https://github.com/unchuko/utility/releases/tag/v1.2.0",
                       "draft":false,"assets":[{"name":"unchuko.apk"}]}"""
                )
            )
            server.start()
            val checker = UpdateChecker(OkHttpClient(), "1.0.0", server.url("/repos/unchuko/utility/releases/latest"))

            val release = checker.latest()

            assertEquals(Release("1.2.0", "https://github.com/unchuko/utility/releases/tag/v1.2.0"), release)
            assertTrue(checker.isUpdate(release!!))
            val request = server.takeRequest()
            assertEquals("/repos/unchuko/utility/releases/latest", request.path)
            assertEquals("application/vnd.github+json", request.getHeader("Accept"))
        }
    }

    @Test
    fun networkFailureOrBadBodyReturnsNull() = runTest {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(500))
            server.enqueue(MockResponse().setBody("not json"))
            // A release page off github.com is never opened.
            server.enqueue(MockResponse().setBody("""{"tag_name":"v9.0.0","html_url":"https://evil.example/x"}"""))
            server.start()
            val checker = UpdateChecker(OkHttpClient(), "1.0.0", server.url("/latest"))
            assertNull(checker.latest())
            assertNull(checker.latest())
            assertNull(checker.latest())
        }
    }

    @Test
    fun productionEndpointIsHttpsGitHubApi() {
        assertEquals(
            "https://api.github.com/repos/someone/app/releases/latest",
            latestReleaseUrl("someone", "app").toString(),
        )
    }
}
