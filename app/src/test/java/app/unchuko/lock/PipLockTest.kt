package app.unchuko.lock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PipLockTest {
    @Test
    fun enteringPipCountsAsBackground() {
        assertEquals(PipLockEvent.Background, pipLockEvent(inPip = true, started = true))
        assertEquals(PipLockEvent.Background, pipLockEvent(inPip = true, started = false))
    }

    @Test
    fun returningToFullScreenWhileStartedCountsAsForeground() {
        assertEquals(PipLockEvent.Foreground, pipLockEvent(inPip = false, started = true))
    }

    @Test
    fun leavingPipWhileStoppedDoesNothing() {
        // PiP was closed: onStop handles it.
        assertNull(pipLockEvent(inPip = false, started = false))
    }
}
