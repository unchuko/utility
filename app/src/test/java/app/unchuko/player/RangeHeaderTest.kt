package app.unchuko.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RangeHeaderTest {
    @Test
    fun fullRange() {
        assertEquals(0L..99L, RangeHeader.parse("bytes=0-99", 1000))
    }

    @Test
    fun openEnded() {
        assertEquals(500L..999L, RangeHeader.parse("bytes=500-", 1000))
    }

    @Test
    fun suffix() {
        assertEquals(900L..999L, RangeHeader.parse("bytes=-100", 1000))
    }

    @Test
    fun outOfBoundsIsNull() {
        assertNull(RangeHeader.parse("bytes=2000-", 1000))
    }

    @Test
    fun absentIsNull() {
        assertNull(RangeHeader.parse(null, 1000))
    }

    @Test
    fun overflowStartIsInvalid() {
        assertNull(RangeHeader.parse("bytes=99999999999999999999-100", 1000))
        assertEquals(RangeHeader.Result.Invalid, RangeHeader.classify("bytes=99999999999999999999-", 1000))
    }
}
