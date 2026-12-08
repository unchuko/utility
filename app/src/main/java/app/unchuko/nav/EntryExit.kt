package app.unchuko.nav

/**
 * Leaves one back stack entry ([entryId]): pops only while it is the current entry, never whatever else is on top.
 * If something was pushed over it meanwhile (a deep link during the swipe-down throw), the leave waits and runs
 * when the entry is on top again ([onTop]), so the screen can't be left stuck on its way out.
 */
class EntryExit(
    private val entryId: String,
    private val currentEntryId: () -> String?,
    /** [swipedAway]: a swipe already threw the screen off the bottom, so the pop can crossfade quickly. */
    private val pop: (swipedAway: Boolean) -> Unit,
) {
    private var waiting: Boolean? = null

    fun leave(swipedAway: Boolean) {
        if (currentEntryId() == entryId) {
            waiting = null
            pop(swipedAway)
        } else {
            waiting = swipedAway
        }
    }

    /** Call whenever the entry may be on top again: runs a leave that had to wait. */
    fun onTop() {
        val swipedAway = waiting ?: return
        if (currentEntryId() != entryId) return
        waiting = null
        pop(swipedAway)
    }
}
