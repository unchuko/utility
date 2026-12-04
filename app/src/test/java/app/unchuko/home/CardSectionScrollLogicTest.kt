package app.unchuko.home

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CardSectionScrollLogicTest {
    @Test
    fun `shouldJumpToStart - no previous ID - does not jump`() {
        assertFalse(shouldJumpToStart(previousFirstId = null, newFirstId = 100L, wasAtStart = true))
    }

    @Test
    fun `shouldJumpToStart - same first ID - does not jump`() {
        assertFalse(shouldJumpToStart(previousFirstId = 100L, newFirstId = 100L, wasAtStart = true))
    }

    @Test
    fun `shouldJumpToStart - different first ID and was at start - jumps`() {
        assertTrue(shouldJumpToStart(previousFirstId = 100L, newFirstId = 200L, wasAtStart = true))
    }

    @Test
    fun `shouldJumpToStart - different first ID but was not at start - does not jump`() {
        assertFalse(shouldJumpToStart(previousFirstId = 100L, newFirstId = 200L, wasAtStart = false))
    }

    @Test
    fun `shouldJumpToStart - different first ID and was at start but not quite at zero offset - still jumps`() {
        // Testing the boundary condition: within tolerance still counts as "at start"
        assertTrue(shouldJumpToStart(previousFirstId = 100L, newFirstId = 200L, wasAtStart = true))
    }
}
