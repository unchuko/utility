package app.unchuko.sheet

import app.unchuko.engine.Selection
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class PresetResolverTest {
    private val dao = InMemoryPresetDao()
    private val resolver = PresetResolver(dao) { 1_000L }

    @Test
    fun rememberedPresetBecomesMyUsualChip() = runTest {
        assertEquals(listOf("Best", "Audio · MP3"), resolver.chipsFor("youtube.com").map { it.label })

        resolver.remember("youtube.com", Selection.Video("137", 1080, "mp4"), "en")

        val chips = resolver.chipsFor("youtube.com")
        assertEquals(listOf("Best", "My usual · 1080p", "Audio · MP3"), chips.map { it.label })
        assertEquals(Selection.Video("137", 1080, "mp4"), chips[1].selection)
        assertEquals(PresetChip.Kind.MyUsual, chips[1].kind)
        assertEquals("en", dao.rows.getValue("youtube.com").subtitlesLang)
        // Keyed by site key: other sites are unaffected.
        assertEquals(listOf("Best", "Audio · MP3"), resolver.chipsFor("vimeo.com").map { it.label })
    }

    @Test
    fun chipSelectionsAreBestAndMp3() = runTest {
        val chips = resolver.chipsFor("youtube.com")
        assertEquals(Selection.Best, chips[0].selection)
        assertEquals(Selection.AudioMp3(320), chips[1].selection)
    }
}
