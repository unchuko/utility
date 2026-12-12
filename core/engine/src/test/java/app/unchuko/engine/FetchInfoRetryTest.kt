package app.unchuko.engine

import app.unchuko.engine.model.MediaInfo
import app.unchuko.engine.model.VideoFormat
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.Assert.*

class FetchInfoRetryTest {
    private val sampleInfo = MediaInfo(
        url = "https://youtube.com/watch?v=test",
        id = "test",
        title = "Test",
        uploader = "Tester",
        site = "youtube.com",
        durationSec = 120,
        thumbnailUrl = null,
        videoFormats = listOf(
            VideoFormat(
                formatId = "299",
                height = 1080,
                fps = 30,
                codec = "avc1",
                ext = "mp4",
                hdr = false,
                sizeBytes = 1000000,
                sizeIsEstimate = false,
                hasAudio = false
            )
        ),
        audioFormats = emptyList(),
        subtitleLangs = emptyList(),
        isPlaylist = false
    )

    @Test
    fun fastFetchSucceedsWithFormatsReturnsFastResult() = runTest {
        var fastCalled = false
        var fullCalled = false

        val result = fetchInfoWithRetry("https://youtube.com/watch?v=test", null, "/cache") { fast ->
            if (fast) {
                fastCalled = true
                sampleInfo
            } else {
                fullCalled = true
                sampleInfo
            }
        }

        assertTrue(fastCalled)
        assertFalse(fullCalled)
        assertEquals(sampleInfo, result)
    }

    @Test
    fun fastFetchReturnsEmptyFormatsRetriesFull() = runTest {
        var fastCalled = false
        var fullCalled = false

        val emptyInfo = sampleInfo.copy(videoFormats = emptyList())

        val result = fetchInfoWithRetry("https://youtube.com/watch?v=test", null, "/cache") { fast ->
            if (fast) {
                fastCalled = true
                emptyInfo
            } else {
                fullCalled = true
                sampleInfo
            }
        }

        assertTrue(fastCalled)
        assertTrue(fullCalled)
        assertEquals(sampleInfo, result)
    }

    @Test
    fun fastFetchFailsWithExtractorOutdatedRetriesFull() = runTest {
        var fastCalled = false
        var fullCalled = false

        val result = fetchInfoWithRetry("https://youtube.com/watch?v=test", null, "/cache") { fast ->
            if (fast) {
                fastCalled = true
                throw EngineFailure(DownloadErrorKind.ExtractorOutdated, "unable to extract")
            } else {
                fullCalled = true
                sampleInfo
            }
        }

        assertTrue(fastCalled)
        assertTrue(fullCalled)
        assertEquals(sampleInfo, result)
    }

    @Test
    fun fastFetchFailsWithNeedsLoginDoesNotRetry() = runTest {
        var fastCalled = false
        var fullCalled = false

        try {
            fetchInfoWithRetry("https://youtube.com/watch?v=test", null, "/cache") { fast ->
                if (fast) {
                    fastCalled = true
                    throw EngineFailure(DownloadErrorKind.NeedsLogin, "login required")
                } else {
                    fullCalled = true
                    sampleInfo
                }
            }
            fail("Expected EngineFailure")
        } catch (e: EngineFailure) {
            assertEquals(DownloadErrorKind.NeedsLogin, e.kind)
        }

        assertTrue(fastCalled)
        assertFalse(fullCalled)
    }

    @Test
    fun fastFetchFailsWithGeoBlockedDoesNotRetry() = runTest {
        var fastCalled = false
        var fullCalled = false

        try {
            fetchInfoWithRetry("https://youtube.com/watch?v=test", null, "/cache") { fast ->
                if (fast) {
                    fastCalled = true
                    throw EngineFailure(DownloadErrorKind.GeoBlocked, "not available in your country")
                } else {
                    fullCalled = true
                    sampleInfo
                }
            }
            fail("Expected EngineFailure")
        } catch (e: EngineFailure) {
            assertEquals(DownloadErrorKind.GeoBlocked, e.kind)
        }

        assertTrue(fastCalled)
        assertFalse(fullCalled)
    }

    @Test
    fun fastFetchFailsWithNetworkDoesNotRetry() = runTest {
        var fastCalled = false
        var fullCalled = false

        try {
            fetchInfoWithRetry("https://youtube.com/watch?v=test", null, "/cache") { fast ->
                if (fast) {
                    fastCalled = true
                    throw EngineFailure(DownloadErrorKind.Network, "network is unreachable")
                } else {
                    fullCalled = true
                    sampleInfo
                }
            }
            fail("Expected EngineFailure")
        } catch (e: EngineFailure) {
            assertEquals(DownloadErrorKind.Network, e.kind)
        }

        assertTrue(fastCalled)
        assertFalse(fullCalled)
    }

    @Test
    fun cancellationDuringFastFetchDoesNotRetry() = runTest {
        var fastCalled = false
        var fullCalled = false

        try {
            fetchInfoWithRetry("https://youtube.com/watch?v=test", null, "/cache") { fast ->
                if (fast) {
                    fastCalled = true
                    throw kotlinx.coroutines.CancellationException("user cancelled")
                } else {
                    fullCalled = true
                    sampleInfo
                }
            }
            fail("Expected CancellationException")
        } catch (e: kotlinx.coroutines.CancellationException) {
            assertEquals("user cancelled", e.message)
        }

        assertTrue(fastCalled)
        assertFalse(fullCalled)
    }

    @Test
    fun emptyAfterFullRetryIsNoMedia() = runTest {
        val photo = sampleInfo.copy(videoFormats = emptyList(), audioFormats = emptyList())
        val e = runCatching { fetchInfoWithRetry("https://www.instagram.com/p/abc/", null, "/cache") { photo } }.exceptionOrNull()
        assertEquals(DownloadErrorKind.NoMedia, (e as EngineFailure).kind)
    }

    @Test
    fun noVideoStderrOnFullFetchIsNoMedia() = runTest {
        val e = runCatching {
            fetchInfoWithRetry("https://www.instagram.com/p/abc/", null, "/cache") {
                throw RuntimeException("ERROR: [Instagram] abc: There is no video in this post")
            }
        }.exceptionOrNull()
        assertEquals(DownloadErrorKind.NoMedia, (e as EngineFailure).kind)
    }

    @Test
    fun drmFailureIsNotFetchedTwice() = runTest {
        var calls = 0
        val e = try {
            fetchInfoWithRetry("https://open.spotify.com/track/x", null, "/cache") {
                calls++
                throw RuntimeException("ERROR: [DRM] The requested site is known to use DRM protection.")
            }
            null
        } catch (e: EngineFailure) {
            e
        }
        assertEquals(1, calls)
        assertEquals(DownloadErrorKind.DrmProtected, e?.kind)
    }
}
