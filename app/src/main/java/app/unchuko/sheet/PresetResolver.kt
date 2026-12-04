package app.unchuko.sheet

import app.unchuko.data.dao.PresetDao
import app.unchuko.data.entities.SitePreset
import app.unchuko.engine.Selection
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/** A site's remembered choice ("My usual"). */
data class SavedPreset(val selection: Selection, val subtitlesLang: String?)

/** Per-site presets, keyed by site *key* ("youtube.com"), never the display name. */
class PresetResolver(
    private val dao: PresetDao,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    suspend fun saved(site: String): SavedPreset? {
        val row = dao.get(site) ?: return null
        val selection = try {
            json.decodeFromString(Selection.serializer(), row.selectionJson)
        } catch (e: SerializationException) {
            return null
        } catch (e: IllegalArgumentException) {
            return null
        }
        return SavedPreset(selection, row.subtitlesLang)
    }

    /**
     * "Best", then "My usual · <label>" (only if one is saved), then "Audio · MP3". A saved preset that is
     * itself Best adds no chip (it would duplicate "Best").
     */
    suspend fun chipsFor(site: String): List<PresetChip> = buildList {
        add(BEST)
        saved(site)?.takeIf { it.selection != Selection.Best }?.let { add(PresetChip("My usual · ${labelOf(it.selection)}", it.selection, PresetChip.Kind.MyUsual)) }
        add(MP3)
    }

    suspend fun remember(site: String, selection: Selection, subs: String?) {
        dao.upsert(
            SitePreset(
                site = site,
                selectionJson = json.encodeToString(Selection.serializer(), selection),
                subtitlesLang = subs,
                updatedAt = clock(),
            )
        )
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }
        val BEST = PresetChip("Best", Selection.Best, PresetChip.Kind.Best)
        val MP3 = PresetChip("Audio · MP3", Selection.AudioMp3(320), PresetChip.Kind.Mp3)

        /** Label of a stored row ("1080p", "MP3"); null if its JSON no longer decodes. */
        fun labelOf(row: SitePreset): String? = try {
            labelOf(json.decodeFromString(Selection.serializer(), row.selectionJson))
        } catch (e: SerializationException) {
            null
        } catch (e: IllegalArgumentException) {
            null
        }

        fun labelOf(selection: Selection): String = when (selection) {
            Selection.Best -> "Best"
            is Selection.Video -> "${selection.height}p"
            is Selection.Audio -> selection.ext.uppercase()
            is Selection.AudioMp3 -> "MP3"
        }
    }
}
