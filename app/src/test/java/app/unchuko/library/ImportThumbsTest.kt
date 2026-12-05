package app.unchuko.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ImportThumbsTest {
    @get:Rule val tmp = TemporaryFolder()

    private class FakePoster(private val result: String?) : PosterMaker {
        var calls = 0
        override fun make(): String? { calls++; return result }
    }

    @Test
    fun sidecarWinsAndNoPosterIsMade() {
        val poster = FakePoster("file:///p.jpg")
        assertEquals("https://i.ytimg.com/a.jpg",
            ImportThumbs.choose("https://i.ytimg.com/a.jpg", "content://t/a.webp", YT, false, poster))
        assertEquals("https://i.ytimg.com/a.jpg", ImportThumbs.choose("https://i.ytimg.com/a.jpg", null, YT, true, poster))
        assertEquals(0, poster.calls)
    }

    @Test
    fun siblingBeatsDerivedAndPoster() {
        val poster = FakePoster("file:///p.jpg")
        assertEquals("content://t/a.webp", ImportThumbs.choose(null, "content://t/a.webp", YT, false, poster))
        assertEquals("content://t/a.webp", ImportThumbs.choose(null, "content://t/a.webp", YT, true, poster))
        assertEquals(0, poster.calls)
    }

    @Test
    fun videoPrefersDerivedYoutubeUrlOverPoster() {
        val poster = FakePoster("file:///p.jpg")
        assertEquals(YT, ImportThumbs.choose(null, null, YT, false, poster))
        assertEquals(0, poster.calls)
    }

    @Test
    fun audioPrefersEmbeddedCoverOverDerivedUrl() {
        val cover = FakePoster("file:///cover.jpg")
        assertEquals("file:///cover.jpg", ImportThumbs.choose(null, null, YT, true, cover))
        assertEquals(1, cover.calls)
        assertEquals(YT, ImportThumbs.choose(null, null, YT, true, FakePoster(null))) // no cover: YouTube still
    }

    @Test
    fun posterIsTheLastResort() {
        val poster = FakePoster("file:///p.jpg")
        assertEquals("file:///p.jpg", ImportThumbs.choose(null, null, null, false, poster))
        assertEquals(1, poster.calls)
        assertNull(ImportThumbs.choose(null, null, null, false, FakePoster(null))) // poster failed: import goes on
    }

    private companion object {
        const val YT = "https://i.ytimg.com/vi/SO4t-jxcMlQ/hqdefault.jpg"
    }

    @Test
    fun siblingImageMatching() {
        val images = HashMap<String, String>()
        listOf(
            "" to "Clip [a].JPG",
            "" to "Clip [a].webp",
            "/sub" to "Song.png",
            "" to "Other [b].jpg",
            "" to "Song.jpeg",
        ).forEach { (dir, name) -> images[ImportThumbs.imageKey(dir, name)] = "content://t$dir/$name" }

        assertEquals("content://t/Clip [a].webp", ImportThumbs.siblingImage("", "Clip [a].mp4", images)) // webp first
        assertEquals("content://t/sub/Song.png", ImportThumbs.siblingImage("/sub", "Song.m4a", images))
        assertEquals("content://t/Song.jpeg", ImportThumbs.siblingImage("", "Song.m4a", images)) // same folder only
        assertNull(ImportThumbs.siblingImage("", "Clip [a] 2.mp4", images)) // different base name
        assertNull(ImportThumbs.siblingImage("/other", "Clip [a].mp4", images))

        val jpgOnly = mapOf(ImportThumbs.imageKey("", "Clip [a].JPG") to "content://t/Clip [a].JPG")
        assertEquals("content://t/Clip [a].JPG", ImportThumbs.siblingImage("", "Clip [a].mkv", jpgOnly))
    }

    @Test
    fun isImage() {
        assertTrue(ImportThumbs.isImage("x.WEBP"))
        assertTrue(ImportThumbs.isImage("x.jpeg"))
        assertFalse(ImportThumbs.isImage("x.info.json"))
        assertFalse(ImportThumbs.isImage("x.mp4"))
    }

    @Test
    fun posterFileNameIsStableSha1() {
        val a = ImportThumbs.posterFileName("content://t/a.mp4")
        assertEquals(a, ImportThumbs.posterFileName("content://t/a.mp4"))
        assertNotEquals(a, ImportThumbs.posterFileName("content://t/b.mp4"))
        assertTrue(a.matches(Regex("[0-9a-f]{40}\\.jpg")))
    }

    @Test
    fun existingPosterIsReused() {
        val dir = ImportThumbs.thumbsDir(tmp.root)
        assertNull(ImportThumbs.existingPoster(dir, "content://t/a.mp4"))
        val poster = File(dir.apply { mkdirs() }, ImportThumbs.posterFileName("content://t/a.mp4")).apply { writeText("x") }
        assertEquals(ImportThumbs.posterUri(poster), ImportThumbs.existingPoster(dir, "content://t/a.mp4"))
        assertNull(ImportThumbs.existingPoster(dir, "content://t/b.mp4"))
    }

    @Test
    fun ownedPosterOnlyUnderThumbsDir() {
        val dir = ImportThumbs.thumbsDir(tmp.root).apply { mkdirs() }
        val poster = File(dir, "abc.jpg")
        assertEquals(poster.canonicalFile, ImportThumbs.ownedPoster(ImportThumbs.posterUri(poster), dir))
        assertEquals(poster.canonicalFile, ImportThumbs.ownedPoster(poster.absolutePath, dir))
        assertNull(ImportThumbs.ownedPoster("https://i.ytimg.com/a.jpg", dir))
        assertNull(ImportThumbs.ownedPoster("content://t/a.webp", dir))
        assertNull(ImportThumbs.ownedPoster(null, dir))
        assertNull(ImportThumbs.ownedPoster(File(tmp.root, "hidden/a.mp4").absolutePath, dir))
        assertNull(ImportThumbs.ownedPoster(dir.absolutePath + "/../a.jpg", dir))
        assertNull(ImportThumbs.ownedPoster(File(dir, "sub/a.jpg").absolutePath, dir))
    }

    @Test
    fun frameTime() {
        assertEquals(1_000_000L, ImportThumbs.frameTimeUs(600_000))
        assertEquals(500_000L, ImportThumbs.frameTimeUs(5_000))
        assertEquals(0L, ImportThumbs.frameTimeUs(null))
        assertEquals(0L, ImportThumbs.frameTimeUs(0))
    }

    @Test
    fun scaling() {
        assertEquals(480 to 270, ImportThumbs.fitWithin(1920, 1080))
        assertEquals(151 to 270, ImportThumbs.fitWithin(1080, 1920))
        assertEquals(320 to 180, ImportThumbs.fitWithin(320, 180)) // never upscales
        assertEquals(4, ImportThumbs.sampleSize(1920, 1080))
        assertEquals(1, ImportThumbs.sampleSize(500, 500))
    }
}
