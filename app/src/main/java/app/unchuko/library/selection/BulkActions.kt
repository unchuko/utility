package app.unchuko.library.selection

import app.unchuko.data.entities.LibraryItem
import app.unchuko.data.entities.MediaKind
import app.unchuko.player.QueueAddResult

/**
 * The player side of the bulk actions, implemented in the app by
 * [PlayerController][app.unchuko.player.PlayerController] (see di/Modules.kt).
 */
interface LibraryPlayback {
    /** Replaces the play queue with [items] (in order) and starts the first, resuming per the resume policy. */
    fun playQueue(items: List<LibraryItem>)

    /** Appends [items] to the current queue (see [PlayerController.addToQueue][app.unchuko.player.PlayerController.addToQueue]). */
    fun addToQueue(items: List<LibraryItem>): QueueAddResult

    /** Drops hidden or deleted items from the queue (and from the notification / Now Playing). */
    fun removeFromQueue(ids: Set<Long>)
}

/** Which screen to open after "Play" started the selection queue. */
sealed interface SelectionPlayTarget {
    /** All audio: the music player (Now Playing). */
    data object NowPlaying : SelectionPlayTarget

    /** Starts with a video: the video player on [itemId] (it reattaches to the already started queue). */
    data class Video(val itemId: Long) : SelectionPlayTarget
}

/**
 * Play rule: the queue is the selection in on-screen order, starting at the first. It opens in the player that
 * handles the first item: a video opens the video player (which follows the queue to the next video), audio
 * opens Now Playing. A Library selection is always one kind (it is pruned to the visible segment), so mixed
 * queues only happen if a caller builds one by hand.
 */
fun selectionPlayTarget(items: List<LibraryItem>): SelectionPlayTarget? {
    val first = items.firstOrNull() ?: return null
    return if (first.kind == MediaKind.Video) SelectionPlayTarget.Video(first.id) else SelectionPlayTarget.NowPlaying
}

/** "Deleted 5 · 1 couldn't be deleted", "Deleted 5", or "Couldn't delete 2 files" when none went. */
fun bulkDeleteMessage(done: Int, failed: Int): String = bulkMessage(done, failed, "Deleted", "delete", "deleted")

/** "Hid 5 · 1 couldn't be hidden", "Hid 5", or "Couldn't hide 2 files" when none went. */
fun bulkHideMessage(done: Int, failed: Int): String = bulkMessage(done, failed, "Hid", "hide", "hidden")

fun queuedMessage(count: Int): String = "Added $count to the queue"

const val ALREADY_QUEUED_MESSAGE = "Already in queue"
const val MIXED_QUEUE_MESSAGE = "Can't mix videos and music in one queue"

/** "1 video", "3 songs"; [kind] null (unknown or mixed) → "2 items". */
fun countNoun(count: Int, kind: MediaKind?): String {
    val noun = when (kind) {
        MediaKind.Video -> if (count == 1) "video" else "videos"
        MediaKind.Audio -> if (count == 1) "song" else "songs"
        null -> if (count == 1) "item" else "items"
    }
    return "$count $noun"
}

/** Title of the bulk delete confirmation: "Delete 3 videos?", "Delete 1 song?". */
fun bulkDeleteTitle(count: Int, kind: MediaKind): String = "Delete ${countNoun(count, kind)}?"

private fun bulkMessage(done: Int, failed: Int, past: String, verb: String, participle: String): String = when {
    done == 0 && failed == 1 -> "Couldn't $verb this file"
    done == 0 -> "Couldn't $verb $failed files"
    failed == 0 -> "$past $done"
    else -> "$past $done · $failed couldn't be $participle"
}
