package app.unchuko.library.selection

import app.unchuko.data.entities.LibraryItem
import app.unchuko.player.PlayerController
import app.unchuko.player.QueueAddResult

/** [LibraryPlayback] on the app's one [PlayerController] (the same Media3 queue single Play uses). */
fun playerPlayback(controller: PlayerController): LibraryPlayback = object : LibraryPlayback {
    override fun playQueue(items: List<LibraryItem>) {
        val first = items.firstOrNull() ?: return
        controller.play(first, audioOnly = false, queue = items)
    }

    override fun addToQueue(items: List<LibraryItem>): QueueAddResult = controller.addToQueue(items)

    override fun removeFromQueue(ids: Set<Long>) = controller.removeFromQueue(ids)
}
