package app.unchuko.library

import app.unchuko.data.entities.LibraryItem
import app.unchuko.data.entities.MediaKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ImportRulesTest {
    private fun file(name: String, size: Long = 100, mime: String? = "video/mp4", uri: String = "content://t/$name") =
        FoundFile(uri, name, mime, size, 1_700_000_000_000L)

    @Test
    fun titleFromFileName() {
        assertEquals("Some Title", ImportRules.titleFromFileName("Some Title [dQw4w9WgXcQ].mp4"))
        assertEquals("A [b] c", ImportRules.titleFromFileName("A [b] c [xyz-1].webm"))
        assertEquals("Plain name", ImportRules.titleFromFileName("Plain name.m4a"))
        assertEquals("[only]", ImportRules.titleFromFileName("[only].mp3"))
        assertEquals("noext", ImportRules.titleFromFileName("noext"))
    }

    @Test
    fun mediaIdFromFileName() {
        assertEquals("dQw4w9WgXcQ", ImportRules.mediaIdFromFileName("Some Title [dQw4w9WgXcQ].mp4"))
        assertNull(ImportRules.mediaIdFromFileName("Plain name.m4a"))
        assertEquals("Some Title [abc].info.json", ImportRules.sidecarNameFor("Some Title [abc].mkv"))
    }

    @Test
    fun kindFromMimeThenExtension() {
        assertEquals(MediaKind.Video, ImportRules.kindOf("video/webm", "x.webm"))
        assertEquals(MediaKind.Audio, ImportRules.kindOf("audio/mpeg", "x.mp3"))
        assertEquals(MediaKind.Audio, ImportRules.kindOf("application/octet-stream", "x.opus"))
        assertEquals(MediaKind.Video, ImportRules.kindOf(null, "x.MKV"))
        assertNull(ImportRules.kindOf("application/json", "x.info.json"))
        assertNull(ImportRules.kindOf("image/jpeg", "x.jpg"))
        assertNull(ImportRules.kindOf(null, "x.lrc"))
    }

    @Test
    fun dedupeByIdAndSizeOrUri() {
        val existing = listOf(
            LibraryItem(sourceUrl = "", mediaId = "abc", title = "t", uploader = null, site = "youtube.com",
                kind = MediaKind.Video, contentUri = "content://media/1", thumbnailUri = null, durationSec = null,
                sizeBytes = 100, formatLabel = "MP4", addedAt = 0),
        )
        val keys = ImportRules.existingKeys(existing)
        val uris = setOf("content://t/seen.mp4")
        assertTrue(ImportRules.isDuplicate(file("T [abc].mp4", 100), keys, uris))
        assertFalse(ImportRules.isDuplicate(file("T [abc].mp4", 101), keys, uris)) // same id, different file
        assertFalse(ImportRules.isDuplicate(file("T [zzz].mp4", 100), keys, uris))
        assertTrue(ImportRules.isDuplicate(file("seen.mp4", 5), keys, uris))
        // No [id]: the file name is the id, so importing the same file twice is skipped.
        val again = ImportRules.existingKeys(listOf(ImportRules.toLibraryItem(file("Plain.mp4", 7), null, null)!!))
        assertTrue(ImportRules.isDuplicate(file("Plain.mp4", 7, uri = "content://other"), again, emptySet()))
    }

    @Test
    fun sidecarMapping() {
        val sidecar = ImportRules.parseSidecar(
            """{"id":"abc","title":"Real Title","uploader":"Chan","webpage_url":"https://www.youtube.com/watch?v=abc",
               "duration":212.6,"thumbnail":"https://i.ytimg.com/vi/abc/hq.jpg","height":1080,"formats":[{"x":1}]}""",
        )!!
        val item = ImportRules.toLibraryItem(file("Real Title [abc].mp4", 999), sidecar, Probe(durationSec = 1, title = "Tag"))!!
        assertEquals("Real Title", item.title)
        assertEquals("Chan", item.uploader)
        assertEquals("youtube.com", item.site)
        assertEquals("https://www.youtube.com/watch?v=abc", item.sourceUrl)
        assertEquals("abc", item.mediaId)
        assertEquals(212, item.durationSec)
        assertEquals("https://i.ytimg.com/vi/abc/hq.jpg", item.thumbnailUri)
        assertEquals("1080p · MP4", item.formatLabel)
        assertEquals(999L, item.sizeBytes)
        assertEquals(1_700_000_000_000L, item.addedAt)
        assertEquals("content://t/Real Title [abc].mp4", item.contentUri)
        assertNull(ImportRules.parseSidecar("not json"))
    }

    @Test
    fun withoutSidecarUsesTagsThenFileName() {
        val tagged = ImportRules.toLibraryItem(file("Song [id1].m4a", mime = "audio/mp4"), null,
            Probe(durationSec = 30, title = "Tagged Song", artist = "Singer", height = 720))!!
        assertEquals("Tagged Song", tagged.title)
        assertEquals("Singer", tagged.uploader)
        assertEquals(MediaKind.Audio, tagged.kind)
        assertEquals("M4A", tagged.formatLabel) // no height for audio
        assertEquals(ImportRules.IMPORTED_SITE, tagged.site)
        val bare = ImportRules.toLibraryItem(file("Clip [id2].webm", mime = null), null, null)!!
        assertEquals("Clip", bare.title)
        assertEquals("id2", bare.mediaId)
        assertNull(ImportRules.toLibraryItem(file("x.txt", mime = "text/plain"), null, null))
        assertNull(bare.thumbnailUri)
    }

    @Test
    fun embeddedSourceUrlGivesTheRealSite() {
        val yt = EmbeddedTags("https://www.youtube.com/watch?v=SO4t-jxcMlQ", genre = "Music")
        val video = ImportRules.toLibraryItem(file("Clip [SO4t-jxcMlQ].mp4"), null, null, tags = yt)!!
        assertEquals("youtube.com", video.site) // a video stays YouTube even with genre=Music
        assertEquals("https://www.youtube.com/watch?v=SO4t-jxcMlQ", video.sourceUrl)
        val song = ImportRules.toLibraryItem(file("Song [SO4t-jxcMlQ].m4a", mime = "audio/mp4"), null, null, tags = yt)!!
        assertEquals("music.youtube.com", song.site)
        val insta = EmbeddedTags("https://www.instagram.com/reel/DgkdM3sSssB/")
        assertEquals("instagram.com", ImportRules.toLibraryItem(file("R [DgkdM3sSssB].mp4"), null, null, tags = insta)!!.site)
        val x = EmbeddedTags("https://twitter.com/u/status/1234567890")
        assertEquals("x.com", ImportRules.toLibraryItem(file("P [1234567890].mp4"), null, null, tags = x)!!.site)
        assertEquals(ImportRules.IMPORTED_SITE, ImportRules.toLibraryItem(file("P.mp4"), null, null, tags = EmbeddedTags())!!.site)
        // A sidecar URL still wins over the tags.
        val sidecar = SidecarInfo(null, null, "https://vimeo.com/1", null, null, null, null)
        assertEquals("vimeo.com", ImportRules.toLibraryItem(file("V.mp4"), sidecar, null, tags = insta)!!.site)
    }

    @Test
    fun siteForRules() {
        assertEquals("youtube.com", ImportRules.siteFor("https://www.youtube.com/watch?v=a", MediaKind.Audio, null))
        assertEquals("youtube.com", ImportRules.siteFor("https://www.youtube.com/watch?v=a", MediaKind.Audio, "Gaming"))
        assertEquals("music.youtube.com", ImportRules.siteFor("https://www.youtube.com/watch?v=a", MediaKind.Audio, "music"))
        assertEquals("music.youtube.com", ImportRules.siteFor("https://music.youtube.com/watch?v=a", MediaKind.Audio, null))
        assertEquals("youtube.com", ImportRules.siteFor("https://youtu.be/a", MediaKind.Video, "Music"))
        assertEquals(ImportRules.IMPORTED_SITE, ImportRules.siteFor("", MediaKind.Video, null))
    }

    @Test
    fun youtubeThumbnailFromUrl() {
        val hq = "https://i.ytimg.com/vi/SO4t-jxcMlQ/hqdefault.jpg"
        assertEquals(hq, ImportRules.youtubeThumbnail("https://www.youtube.com/watch?v=SO4t-jxcMlQ"))
        assertEquals(hq, ImportRules.youtubeThumbnail("https://www.youtube.com/watch?feature=x&v=SO4t-jxcMlQ&t=3"))
        assertEquals(hq, ImportRules.youtubeThumbnail("https://music.youtube.com/watch?v=SO4t-jxcMlQ"))
        assertEquals(hq, ImportRules.youtubeThumbnail("https://youtu.be/SO4t-jxcMlQ"))
        assertEquals(hq, ImportRules.youtubeThumbnail("https://www.youtube.com/shorts/SO4t-jxcMlQ"))
        assertEquals(hq, ImportRules.youtubeThumbnail("https://m.youtube.com/watch?v=SO4t-jxcMlQ"))
        assertNull(ImportRules.youtubeThumbnail("https://www.instagram.com/reel/DgkdM3sSssB/"))
        assertNull(ImportRules.youtubeThumbnail("https://x.com/u/status/1234567890"))
        assertNull(ImportRules.youtubeThumbnail("https://www.youtube.com/playlist?list=PL1"))
        assertNull(ImportRules.youtubeThumbnail("https://www.youtube.com/watch?v=short"))
        assertNull(ImportRules.youtubeThumbnail(null))
        assertEquals(hq, ImportRules.youtubeThumbnail("https://www.youtube-nocookie.com/embed/SO4t-jxcMlQ"))
        assertNull(ImportRules.youtubeThumbnail("https://www.youtube.com/embed/videoseries?list=PL1")) // a playlist
    }

    @Test
    fun thumbnailIsPassedIn() {
        val local = ImportRules.toLibraryItem(file("Clip [id2].webm"), null, null, thumbnail = "file:///thumbs/x.jpg")!!
        assertEquals("file:///thumbs/x.jpg", local.thumbnailUri)
        val sidecar = SidecarInfo(null, null, null, null, null, thumbnail = "https://i.ytimg.com/a.jpg", height = null)
        assertEquals("https://i.ytimg.com/a.jpg", ImportRules.toLibraryItem(file("C.mp4"), sidecar, null)!!.thumbnailUri)
    }

    @Test
    fun otherFolderHint() {
        assertEquals("Also import Music/Unchuko", ImportRules.otherFolderHint("primary:Movies/Unchuko"))
        assertEquals("Also import Movies/Unchuko", ImportRules.otherFolderHint("primary:Music/Unchuko/"))
        assertNull(ImportRules.otherFolderHint("primary:Download"))
    }

    @Test
    fun subtitleLang() {
        assertEquals("en", ImportRules.subtitleLang("Clip [id].mp4", "Clip [id].en.vtt"))
        assertEquals("pt-BR", ImportRules.subtitleLang("Clip [id].mkv", "Clip [id].pt-BR.vtt"))
        assertNull(ImportRules.subtitleLang("Clip [id].mp4", "Other [id].en.vtt"))
        assertNull(ImportRules.subtitleLang("Clip [id].mp4", "Clip [id].en.srt"))
        assertNull(ImportRules.subtitleLang("Clip [id].mp4", "Clip [id].a/b.vtt"))
    }

    @Test
    fun siblingDocumentIds() {
        assertEquals("primary:Movies/Unchuko/a.info.json",
            app.unchuko.download.siblingDocumentId("primary:Movies/Unchuko/a.mp4", "a.info.json"))
        assertEquals("primary:a.info.json", app.unchuko.download.siblingDocumentId("primary:a.mp4", "a.info.json"))
    }

    @Test
    fun failedAndHintLabels() {
        assertEquals("Couldn't read this folder", ImportState.Failed.label)
        assertEquals("Imported 2 items. Also import Music/Unchuko",
            ImportState.Finished(2, 0, 0, "Also import Music/Unchuko").label)
    }

    @Test
    fun progressAndSummaryLabels() {
        assertEquals("Imported 12 of 40", ImportState.Importing(12, 40).label)
        assertEquals("Imported 3 items · 2 already in Library · 1 couldn't be read", ImportState.Finished(3, 2, 1).label)
        assertEquals("Imported 1 item", ImportState.Finished(1, 0, 0).label)
        assertNull(ImportState.Idle.label)
    }
}
