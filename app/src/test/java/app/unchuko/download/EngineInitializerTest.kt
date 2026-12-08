package app.unchuko.download

import app.unchuko.engine.FakeMediaEngine
import app.unchuko.engine.MediaEngine
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class EngineInitializerTest {

    private class GatedEngine(
        val ffmpegGate: CompletableDeferred<Unit> = CompletableDeferred(),
        val fetchGate: CompletableDeferred<Unit> = CompletableDeferred(Unit),
    ) : MediaEngine by FakeMediaEngine() {
        var fetchInits = 0
        var ffmpegInits = 0
        var failFetchOnce = false

        override suspend fun init() {
            fetchInits++
            fetchGate.await()
            if (failFetchOnce) {
                failFetchOnce = false
                error("unpack failed")
            }
        }

        override suspend fun initFfmpeg() {
            ffmpegInits++
            ffmpegGate.await()
        }
    }

    @Test
    fun fetchDoesNotWaitForFfmpeg() = runTest(UnconfinedTestDispatcher()) {
        val engine = GatedEngine()
        val init = EngineInitializer(engine)

        // App start-up runs the full init and blocks in the FFmpeg part.
        val full = launch { init.ensure() }
        assertEquals(1, engine.ffmpegInits)
        assertFalse(full.isCompleted)

        // A share arriving meanwhile is ready at once.
        var fetchReady = false
        launch { init.ensureFetch(); fetchReady = true }
        assertTrue(fetchReady)
        assertEquals(1, engine.fetchInits)

        engine.ffmpegGate.complete(Unit)
        assertTrue(full.isCompleted)
    }

    @Test
    fun downloadWaitsForFfmpeg() = runTest(UnconfinedTestDispatcher()) {
        val engine = GatedEngine()
        val init = EngineInitializer(engine)

        var downloadReady = false
        launch { init.ensureDownload(); downloadReady = true }
        assertFalse(downloadReady)

        engine.ffmpegGate.complete(Unit)
        assertTrue(downloadReady)
        assertEquals(1, engine.fetchInits)
        assertEquals(1, engine.ffmpegInits)
    }

    @Test
    fun downloadWaitsForFetchPartFirst() = runTest(UnconfinedTestDispatcher()) {
        val engine = GatedEngine(ffmpegGate = CompletableDeferred(Unit), fetchGate = CompletableDeferred())
        val init = EngineInitializer(engine)

        var downloadReady = false
        launch { init.ensureDownload(); downloadReady = true }
        assertFalse(downloadReady)
        assertEquals(0, engine.ffmpegInits)

        engine.fetchGate.complete(Unit)
        assertTrue(downloadReady)
        assertEquals(1, engine.ffmpegInits)
    }

    @Test
    fun eachPartRunsOnceAcrossConcurrentCallers() = runTest(UnconfinedTestDispatcher()) {
        val engine = GatedEngine(fetchGate = CompletableDeferred())
        val init = EngineInitializer(engine)

        val jobs = List(3) { launch { init.ensureDownload() } } + List(3) { launch { init.ensureFetch() } }
        engine.fetchGate.complete(Unit)
        engine.ffmpegGate.complete(Unit)
        jobs.forEach { assertTrue(it.isCompleted) }
        init.ensure()

        assertEquals(1, engine.fetchInits)
        assertEquals(1, engine.ffmpegInits)
    }

    @Test
    fun failedPartIsRetriedByNextCaller() = runTest(UnconfinedTestDispatcher()) {
        val engine = GatedEngine(ffmpegGate = CompletableDeferred(Unit))
        engine.failFetchOnce = true
        val init = EngineInitializer(engine)

        assertTrue(runCatching { init.ensureFetch() }.isFailure)
        init.ensureDownload()

        assertEquals(2, engine.fetchInits)
        assertEquals(1, engine.ffmpegInits)
    }
}
