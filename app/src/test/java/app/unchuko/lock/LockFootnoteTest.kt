package app.unchuko.lock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LockFootnoteTest {
    @Test
    fun attemptsLeftAndCountdown() {
        assertNull(lockFootnote(0, 0))
        assertNull(lockFootnote(1, 0))
        assertEquals("3 attempts left before a 30-second lockout", lockFootnote(2, 0))
        assertEquals("1 attempt left before a 30-second lockout", lockFootnote(4, 0))
        assertEquals("1 attempt left before a 1-minute lockout", lockFootnote(5, 0))
        assertEquals("1 attempt left before a 15-minute lockout", lockFootnote(9, 0))
        assertEquals("Try again in 0:30", lockFootnote(5, 30_000))
        assertEquals("Try again in 0:30", lockFootnote(5, 29_001))
        assertEquals("Try again in 15:00", lockFootnote(8, 900_000))
        assertEquals("Enter your 6-digit PIN", enterPinSubtitle(6))
        assertEquals("Enter your PIN", enterPinSubtitle(8))
    }
}
