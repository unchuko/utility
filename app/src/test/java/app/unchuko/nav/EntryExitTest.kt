package app.unchuko.nav

import kotlin.test.assertEquals
import org.junit.Test

class EntryExitTest {
    private var current: String? = "player"
    private val pops = mutableListOf<Boolean>()
    private val exit = EntryExit("player", { current }) { swipedAway ->
        pops += swipedAway
        current = "tabs"
    }

    @Test
    fun popsTheEntryWhileOnTopAndSaysWhetherASwipeThrewItAway() {
        exit.leave(swipedAway = true)
        assertEquals(listOf(true), pops)
    }

    @Test
    fun closeAndBackLeaveWithoutTheQuickCrossfade() {
        exit.leave(swipedAway = false)
        assertEquals(listOf(false), pops)
    }

    @Test
    fun aRoutePushedDuringTheThrowIsNotPoppedInsteadAndTheEntryLeavesOnceBackOnTop() {
        current = "login" // a deep link arrived while the swipe was throwing the player away
        exit.leave(swipedAway = true)
        assertEquals(emptyList(), pops, "the deep link's screen stays")

        exit.onTop() // still under the deep link: nothing
        assertEquals(emptyList(), pops)

        current = "player" // the deep link's screen was closed
        exit.onTop()
        assertEquals(listOf(true), pops)
        exit.onTop()
        assertEquals(listOf(true), pops, "left exactly once")
    }

    @Test
    fun onTopWithoutAPendingLeaveDoesNothing() {
        exit.onTop()
        assertEquals(emptyList(), pops)
    }
}
