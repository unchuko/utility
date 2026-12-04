package app.unchuko.engine

import org.junit.Assert.*
import org.junit.Test

class ErrorClassifierTest {

    @Test
    fun classifiesNoSpace() {
        val stderr = "ERROR: [Errno 28] No space left on device"
        assertEquals(DownloadErrorKind.NoSpace, ErrorClassifier.classify(stderr))
    }

    @Test
    fun classifiesLogin() {
        val stderr = "ERROR: [Instagram] abc: Requested content is not available, rate-limit reached or login required. Use --cookies"
        assertEquals(DownloadErrorKind.NeedsLogin, ErrorClassifier.classify(stderr))
    }

    @Test
    fun classifiesOutdated() {
        val stderr = "ERROR: [youtube] x: nsig extraction failed: You may experience throttling"
        assertEquals(DownloadErrorKind.ExtractorOutdated, ErrorClassifier.classify(stderr))
    }

    @Test
    fun classifiesUnknown() {
        val stderr = "boom"
        assertEquals(DownloadErrorKind.Unknown, ErrorClassifier.classify(stderr))
    }
}
