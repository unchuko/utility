package app.unchuko.download

import java.io.File
import java.io.IOException

/**
 * VTT subtitles for library items (Ruling R24): yt-dlp writes `<base>.<lang>.vtt` next to the media in the
 * staging dir; after a download they move to `filesDir/subs/<libraryItemId>.<lang>.vtt` for the video player.
 */
class SubtitleStore(val dir: File) {
    private val langPattern = Regex("^[A-Za-z0-9_-]{1,32}$")

    /** Moves `<media base>.<lang>.vtt` siblings of [media] into [dir] for [itemId]; returns the languages moved. */
    fun moveFromStaging(media: File, itemId: Long): List<String> {
        val parent = media.parentFile ?: return emptyList()
        val prefix = media.nameWithoutExtension + "."
        val moved = mutableListOf<String>()
        parent.listFiles()?.forEach { file ->
            val name = file.name
            if (!file.isFile || !name.startsWith(prefix) || !name.endsWith(".vtt", ignoreCase = true)) return@forEach
            val lang = name.removePrefix(prefix).dropLast(".vtt".length)
            if (!langPattern.matches(lang)) return@forEach
            dir.mkdirs()
            val target = File(dir, "$itemId.$lang.vtt")
            if (!file.renameTo(target)) {
                file.copyTo(target, overwrite = true)
                file.delete()
            }
            moved += lang
        }
        return moved.sorted()
    }

    /** Stores [text] as [itemId]'s [lang] subtitle (imported items); false for an invalid language code. */
    fun importVtt(itemId: Long, lang: String, text: String): Boolean {
        if (!langPattern.matches(lang)) return false
        dir.mkdirs()
        File(dir, "$itemId.$lang.vtt").writeText(text)
        return true
    }

    /** Languages stored for [itemId], sorted. */
    fun languages(itemId: Long): List<String> {
        val prefix = "$itemId."
        return dir.listFiles()
            ?.map { it.name }
            ?.filter { it.startsWith(prefix) && it.endsWith(".vtt") }
            ?.map { it.removePrefix(prefix).removeSuffix(".vtt") }
            ?.filter { langPattern.matches(it) }
            ?.sorted()
            .orEmpty()
    }

    /** The VTT file for [itemId]/[lang] if it exists and canonically lives directly inside [dir]. */
    fun file(itemId: Long, lang: String): File? {
        if (!langPattern.matches(lang)) return null
        return try {
            val root = dir.canonicalFile
            val f = File(dir, "$itemId.$lang.vtt").canonicalFile
            f.takeIf { it.parentFile == root && it.isFile }
        } catch (_: IOException) {
            null
        }
    }

    /** Deletes every subtitle of [itemId] (called when the library item is deleted). */
    fun delete(itemId: Long) {
        languages(itemId).forEach { File(dir, "$itemId.$it.vtt").delete() }
    }
}
