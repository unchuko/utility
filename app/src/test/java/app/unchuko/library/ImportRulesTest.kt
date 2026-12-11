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
        assertEquals(MediaKind.Audio, ImportRules.otherFolderKind("primary:Movies/Unchuko"))
        assertEquals(MediaKind.Video, ImportRules.otherFolderKind("primary:Music/Unchuko/"))
        assertNull(ImportRules.otherFolderKind("primary:Download"))
    }

    @Test
    fun summaryLeavesOutTheHint() {
        assertEquals("Imported 2 items", ImportState.Finished(2, 0, 0, "Also import Music/Unchuko").summary)
        assertNull(ImportState.Idle.summary)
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
        assertEquals("Checked 12 of 40", ImportState.Importing(12, 40).label)
        assertEquals("Imported 3 items · 2 already in Library · 1 couldn't be read", ImportState.Finished(3, 2, 1).label)
        assertEquals("Imported 1 item", ImportState.Finished(1, 0, 0).label)
        assertNull(ImportState.Idle.label)
    }

    @Test
    fun updatedLabels() {
        assertEquals("Imported 3 items · Updated 14", ImportState.Finished(3, 0, 0, updated = 14).label)
        assertEquals("Updated 14 items", ImportState.Finished(0, 0, 0, updated = 14).label)
        assertEquals("Updated 1 item · 2 already in Library", ImportState.Finished(0, 2, 0, updated = 1).label)
        assertEquals("Updated 2 items. Also import Music/Unchuko",
            ImportState.Finished(0, 0, 0, "Also import Music/Unchuko", updated = 2).label)
        // Progress counts files checked; imports and updates are shown separately, only once there are any.
        assertEquals("Checked 12 of 40 · Updated 5", ImportState.Importing(12, 40, updated = 5).label)
        assertEquals("Checked 12 of 40 · Imported 3 · Updated 5", ImportState.Importing(12, 40, 3, 5).label)
        assertEquals("Checked 12 of 40 · Imported 1", ImportState.Importing(12, 40, imported = 1).label)
    }

    private fun row(
        site: String = ImportRules.IMPORTED_SITE,
        thumb: String? = null,
        uri: String = "content://t/Clip [abc].mp4",
        sourceUrl: String = "",
        hidden: Boolean = false,
    ) = LibraryItem(id = 7, sourceUrl = sourceUrl, mediaId = "abc", title = "Clip", uploader = null, site = site,
        kind = MediaKind.Video, contentUri = uri, thumbnailUri = thumb, durationSec = 10, sizeBytes = 100,
        formatLabel = "MP4", addedAt = 5, isHidden = hidden, resumePositionMs = 1234)

    @Test
    fun needsEnrichment() {
        val f = file("Clip [abc].mp4", 100)
        // Old import without a site label: enrich, with or without a thumbnail.
        assertTrue(ImportRules.needsEnrichment(row(), f))
        assertTrue(ImportRules.needsEnrichment(row(thumb = "file:///x.jpg"), f))
        // Import that got its site but no thumbnail (same document): enrich.
        assertTrue(ImportRules.needsEnrichment(row(site = "youtube.com", sourceUrl = "https://youtu.be/abc"), f))
        // Already complete: leave it.
        assertFalse(ImportRules.needsEnrichment(row(site = "youtube.com", thumb = "https://i.ytimg.com/x.jpg"), f))
        // In-app download (MediaStore uri, real site) matched by dedupe key: never touched, even without a thumbnail.
        assertFalse(ImportRules.needsEnrichment(row(site = "youtube.com", uri = "content://media/1",
            sourceUrl = "https://youtu.be/abc"), f))
        // Hidden rows are never enriched (a match can only be a public duplicate of the hidden file).
        assertFalse(ImportRules.needsEnrichment(row(hidden = true, uri = "/data/hidden/Clip.mp4"), f))
        assertFalse(ImportRules.needsEnrichment(row(hidden = true), f))
    }

    @Test
    fun enrichedKeepsIdentityAndState() {
        val old = row()
        val fresh = ImportRules.toLibraryItem(file("Clip [abc].mp4", 100, uri = "content://t2/Clip [abc].mp4"), null,
            Probe(durationSec = 11, artist = "Chan"), "https://i.ytimg.com/vi/abc/hqdefault.jpg",
            EmbeddedTags(sourceUrl = "https://www.youtube.com/watch?v=abcdefghijk"))!!
        val e = ImportRules.enriched(old, fresh)
        assertEquals(7L, e.id)
        assertEquals(old.contentUri, e.contentUri)
        assertEquals(5L, e.addedAt)
        assertEquals(1234L, e.resumePositionMs)
        assertEquals(false, e.isHidden)
        assertEquals("abc", e.mediaId)
        assertEquals(100L, e.sizeBytes)
        assertEquals("youtube.com", e.site)
        assertEquals("https://www.youtube.com/watch?v=abcdefghijk", e.sourceUrl)
        assertEquals("Chan", e.uploader)
        assertEquals("https://i.ytimg.com/vi/abc/hqdefault.jpg", e.thumbnailUri)
        assertEquals(10, e.durationSec) // only missing fields are filled
        assertTrue(ImportRules.enriched(row(hidden = true), fresh).isHidden)
    }

    @Test
    fun enrichedKeepsAnExistingThumbnail() {
        val fresh = ImportRules.toLibraryItem(file("Clip [abc].mp4", 100), null, null, "https://i.ytimg.com/new.jpg")!!
        assertEquals("file:///p.jpg", ImportRules.enriched(row(thumb = "file:///p.jpg"), fresh).thumbnailUri)
    }

    @Test
    fun enrichedNeverLosesWhatTheRowHad() {
        val old = row(site = "vimeo.com", thumb = "file:///p.jpg", sourceUrl = "https://vimeo.com/1").copy(uploader = "U")
        val bare = ImportRules.toLibraryItem(file("Clip [abc].mp4", 100), null, null)!!
        assertEquals(old, ImportRules.enriched(old, bare))
    }

    @Test
    fun findExistingPrefersUriThenKey() {
        val byUri = row(uri = "content://t/Clip [abc].mp4")
        val byKey = row(uri = "content://media/9").copy(id = 9)
        val f = file("Clip [abc].mp4", 100)
        assertEquals(byUri, ImportRules.findExisting(f, mapOf(byUri.contentUri to byUri), mapOf("abc|100" to byKey)))
        assertEquals(byKey, ImportRules.findExisting(f, emptyMap(), mapOf("abc|100" to byKey)))
        assertNull(ImportRules.findExisting(file("Other.mp4", 3), emptyMap(), mapOf("abc|100" to byKey)))
    }
}
