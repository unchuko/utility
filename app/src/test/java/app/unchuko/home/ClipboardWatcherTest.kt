package app.unchuko.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Fake clipboard: every copy gets a new timestamp; counts clip-data reads. */
class FakeClipboard(initial: String? = null) : ClipboardSource {
    private var timestamp = 1L

    /** When set, reported instead of the per-copy timestamp (e.g. 0 = platform gave no timestamp). */
    var fixedTimestamp: Long? = null
    var reads = 0
        private set
    var text: String? = initial
        set(value) {
            field = value
            timestamp++
        }

    override fun textClipTimestamp(): Long? = text?.let { fixedTimestamp ?: timestamp }

    override fun primaryText(): String? {
        reads++
        return text
    }
}

class ClipboardWatcherTest {
    private val clip = FakeClipboard()
    private val watcher = ClipboardWatcher(clip)

    @Test
    fun sameUrlOfferedOnce() {
        clip.text = "Look at this https://youtu.be/abc!"
        assertEquals("https://youtu.be/abc", watcher.candidate())
        assertNull(watcher.candidate())

        clip.text = "https://vimeo.com/42"
        assertEquals("https://vimeo.com/42", watcher.candidate())

        clip.text = "https://youtu.be/abc" // copied again: still the same URL, not offered twice
        assertNull(watcher.candidate())
    }

    @Test
    fun dismissedUrlNotOffered() {
        watcher.dismiss("https://youtu.be/abc")
        clip.text = "https://youtu.be/abc"
        assertNull(watcher.candidate())

        watcher.markOpened("https://x.com/a/status/1")
        clip.text = "https://x.com/a/status/1"
        assertNull(watcher.candidate())
    }

    @Test
    fun nonUrlIgnored() {
        clip.text = "just some copied words"
        assertNull(watcher.candidate())
        clip.text = null
        assertNull(watcher.candidate())

        // A non-URL clip does not burn the next URL.
        clip.text = "https://youtu.be/abc"
        assertEquals("https://youtu.be/abc", watcher.candidate())
    }

    @Test
    fun sameClipTimestampNotReadTwice() {
        clip.text = "just words"
        watcher.candidate()
        watcher.candidate()
        watcher.candidate()
        assertEquals(1, clip.reads)

        clip.text = null // no text clip: description check only, no data read
        watcher.candidate()
        assertEquals(1, clip.reads)

        clip.text = "https://youtu.be/abc"
        assertEquals("https://youtu.be/abc", watcher.candidate())
        assertNull(watcher.candidate())
        assertEquals(2, clip.reads)
    }

    @Test
    fun zeroTimestampStillDetectsNewClip() {
        clip.fixedTimestamp = 0
        clip.text = "https://youtu.be/abc"
        assertEquals("https://youtu.be/abc", watcher.candidate(resumeGeneration = 1))
        assertNull(watcher.candidate(resumeGeneration = 1)) // same resume: not read again
        assertEquals(1, clip.reads)

        clip.text = "https://vimeo.com/42"
        assertEquals("https://vimeo.com/42", watcher.candidate(resumeGeneration = 2))

        // Next resume, clip unchanged: read once more, but the URL set dedupes it.
        assertNull(watcher.candidate(resumeGeneration = 3))
        assertEquals(3, clip.reads)
    }
}
