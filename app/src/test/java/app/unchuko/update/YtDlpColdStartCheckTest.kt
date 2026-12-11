package app.unchuko.update

import app.unchuko.download.EngineInitializer
import app.unchuko.engine.FakeMediaEngine
import app.unchuko.engine.MediaEngine
import app.unchuko.engine.UpdateOutcome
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
class YtDlpColdStartCheckTest {

    private class GatedEngine : MediaEngine by FakeMediaEngine() {
        val ffmpegGate = CompletableDeferred<Unit>()
        var fetchReady = false
        override suspend fun init() { fetchReady = true }
        override suspend fun initFfmpeg() { ffmpegGate.await() }
    }

    @Test
    fun checkDoesNotWaitForFfmpegUnpack() = runTest(UnconfinedTestDispatcher()) {
        val engine = GatedEngine()
        val init = EngineInitializer(engine)
        var checkedAfterFetchPrep = false
        val cold = YtDlpColdStartCheck(
            ensureFetch = init::ensureFetch,
            check = { checkedAfterFetchPrep = engine.fetchReady; CheckRun.Ran(UpdateOutcome.UpToDate) },
            retry = {},
        )
        // Process start runs the full engine init (it blocks in the FFmpeg part)...
        backgroundScope.launch { init.ensure() }
        // ...then the first activity starts the check.
        cold.start(backgroundScope)
        // FFmpeg is still unpacking, yet the check already ran (after Python/yt-dlp prep).
        assertFalse(engine.ffmpegGate.isCompleted)
        assertTrue(checkedAfterFetchPrep)
        engine.ffmpegGate.complete(Unit)
    }

    @Test
    fun warmResumeDoesNotCheck() = runTest(UnconfinedTestDispatcher()) {
        var checks = 0
        val cold = YtDlpColdStartCheck(
            ensureFetch = {},
            check = { checks++; CheckRun.Ran(UpdateOutcome.UpToDate) },
            retry = {},
        )
        assertTrue(cold.start(backgroundScope))
        // Anything calling it again in the same process (a resume) is a no-op.
        assertFalse(cold.start(backgroundScope))
        assertEquals(1, checks)
    }

    @Test
    fun busyOrFailedSchedulesTheRetry() = runTest(UnconfinedTestDispatcher()) {
        val delays = mutableListOf<Long>()
        for (run in listOf(CheckRun.Busy, CheckRun.Ran(UpdateOutcome.Failed("x")), CheckRun.Ran(UpdateOutcome.UpToDate))) {
            YtDlpColdStartCheck(ensureFetch = {}, check = { run }, retry = { delays += it })
                .start(backgroundScope)
        }
        assertEquals(listOf(15L, 60L), delays)
    }

    @Test
    fun fetchPrepFailureStillChecks() = runTest(UnconfinedTestDispatcher()) {
        var checks = 0
        YtDlpColdStartCheck(
            ensureFetch = { error("unpack failed") },
            check = { checks++; CheckRun.Ran(UpdateOutcome.UpToDate) },
            retry = {},
        ).start(backgroundScope)
        assertEquals(1, checks)
    }
}
