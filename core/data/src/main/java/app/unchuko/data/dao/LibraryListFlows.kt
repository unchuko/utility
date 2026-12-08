package app.unchuko.data.dao

import app.unchuko.data.entities.LibraryItem
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged

/** True when [a] and [b] hold the same items in the same order, ignoring each item's resume position. */
fun sameIgnoringResume(a: List<LibraryItem>, b: List<LibraryItem>): Boolean =
    a.size == b.size && a.indices.all { i -> a[i] == b[i].copy(resumePositionMs = a[i].resumePositionMs) }

/**
 * Drops re-emissions that differ only in resume positions. Playback saves the position every few seconds and
 * Room re-runs every library query on each write; lists that don't show the position needn't redraw for it.
 * The items kept may carry an older resume position: read it fresh ([LibraryDao.byId]) where it matters.
 */
fun Flow<List<LibraryItem>>.distinctIgnoringResume(): Flow<List<LibraryItem>> =
    distinctUntilChanged(::sameIgnoringResume)
