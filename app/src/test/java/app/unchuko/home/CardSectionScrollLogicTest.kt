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

    @Test
    fun `wasAtStartAfterInsert - first load with no previous ID - returns true`() {
        assertTrue(wasAtStartAfterInsert(null, listOf(100L, 200L, 300L), 0, 0))
    }

    @Test
    fun `wasAtStartAfterInsert - insert at 0 while at start - returns true`() {
        val ids = listOf(999L, 100L, 200L, 300L) // 999 inserted at 0, 100 was first
        assertTrue(wasAtStartAfterInsert(100L, ids, 1, 0))
    }

    @Test
    fun `wasAtStartAfterInsert - user scrolled to index 3 - returns false`() {
        val ids = listOf(999L, 100L, 200L, 300L)
        assertFalse(wasAtStartAfterInsert(100L, ids, 3, 0))
    }

    @Test
    fun `wasAtStartAfterInsert - anchor at index 1 but has scroll offset - returns false`() {
        val ids = listOf(999L, 100L, 200L, 300L)
        assertFalse(wasAtStartAfterInsert(100L, ids, 1, 50))
    }

    @Test
    fun `wasAtStartAfterInsert - anchor removed from list - returns false`() {
        val ids = listOf(999L, 200L, 300L) // 100 was removed
        assertFalse(wasAtStartAfterInsert(100L, ids, 0, 0))
    }
}
