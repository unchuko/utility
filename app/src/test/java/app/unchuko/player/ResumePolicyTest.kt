package app.unchuko.player

import org.junit.Assert.assertEquals
import org.junit.Test

class ResumePolicyTest {
    @Test
    fun startsAtZeroNearEnd() {
        assertEquals(0L, ResumePolicy.startPositionMs(resumeMs = 96_000, durationMs = 100_000))
    }

    @Test
    fun startsAtZeroBeforeFiveSeconds() {
        assertEquals(0L, ResumePolicy.startPositionMs(resumeMs = 4_999, durationMs = 100_000))
    }

    @Test
    fun resumesInMiddle() {
        assertEquals(42_000L, ResumePolicy.startPositionMs(resumeMs = 42_000, durationMs = 100_000))
    }
}
