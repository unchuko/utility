package app.unchuko.library

import java.io.File
import java.security.MessageDigest

/**
 * Pure thumbnail rules for imported files (unit-tested). Per item, in order: the sidecar's https `thumbnail`,
 * a sibling image with the same base name, a YouTube thumbnail URL from the embedded source URL, else a
 * poster made locally from the file into `filesDir/thumbs/`.
 */
object ImportThumbs {
    /** Sibling image extensions, most preferred first (yt-dlp writes `.webp` by default). */
    val IMAGE_EXT = listOf("webp", "jpg", "jpeg", "png")

    const val DIR_NAME = "thumbs"
    const val MAX_W = 480
    const val MAX_H = 270
    const val JPEG_QUALITY = 80

    fun thumbsDir(filesDir: File): File = File(filesDir, DIR_NAME)

    fun isImage(name: String): Boolean = ImportRules.extension(name) in IMAGE_EXT

    private fun base(name: String): String = if ('.' in name) name.substringBeforeLast('.') else name

    /** Key for the walk's image map: folder + base name + lower-case extension. */
    fun imageKey(dir: String, name: String): String = "$dir/${base(name)}.${ImportRules.extension(name)}"

    /** "Clip [id].webp" (or .jpg/.jpeg/.png, any case) in the same folder as "Clip [id].mp4"; null if none. */
    fun siblingImage(dir: String, mediaName: String, images: Map<String, String>): String? {
        val b = base(mediaName)
        return IMAGE_EXT.firstNotNullOfOrNull { images["$dir/$b.$it"] }
    }

    /**
     * Sidecar URL, else sibling image, else a URL derived from the embedded source (YouTube's
     * `hqdefault.jpg`), else [poster] (only asked for when all of those are missing). For [audio] the
     * poster (the embedded square cover) comes before the derived 16:9 video still.
     */
    fun choose(sidecarThumb: String?, sibling: String?, derived: String?, audio: Boolean, poster: PosterMaker): String? =
        sidecarThumb ?: sibling ?: if (audio) poster.make() ?: derived else derived ?: poster.make()

    /** Stable poster file name for a document: sha1 of its URI. */
    fun posterFileName(documentUri: String): String =
        MessageDigest.getInstance("SHA-1").digest(documentUri.toByteArray())
            .joinToString("") { "%02x".format(it) } + ".jpg"

    /** The stored thumbnail value for a poster file (a file:// URI; Coil and Media3 both read it). */
    fun posterUri(file: File): String = "file://" + file.absolutePath

    /** The poster an earlier run already made for [documentUri] (non-empty file in [thumbsDir]); else null. */
    fun existingPoster(thumbsDir: File, documentUri: String): String? =
        File(thumbsDir, posterFileName(documentUri)).takeIf { it.isFile && it.length() > 0 }?.let(::posterUri)

    /** The poster file behind [thumbnailUri] if it is one we generated (lives under [thumbsDir]); else null. */
    fun ownedPoster(thumbnailUri: String?, thumbsDir: File): File? {
        val path = when {
            thumbnailUri.isNullOrBlank() -> return null
            thumbnailUri.startsWith("file://") -> thumbnailUri.removePrefix("file://")
            thumbnailUri.startsWith("/") -> thumbnailUri
            else -> return null // https, content://
        }
        val file = File(path).canonicalFile
        return file.takeIf { it.parentFile == thumbsDir.canonicalFile }
    }

    /** Frame time for the poster: min(1 s, duration / 10), in µs; 0 when the duration is unknown. */
    fun frameTimeUs(durationMs: Long?): Long =
        if (durationMs == null || durationMs <= 0) 0L else minOf(1_000_000L, durationMs * 1000 / 10)

    /** [w]x[h] scaled down (never up) to fit [maxW]x[maxH], keeping the aspect ratio. */
    fun fitWithin(w: Int, h: Int, maxW: Int = MAX_W, maxH: Int = MAX_H): Pair<Int, Int> {
        if (w <= 0 || h <= 0) return w to h
        val scale = minOf(1.0, maxW.toDouble() / w, maxH.toDouble() / h)
        return maxOf(1, (w * scale).toInt()) to maxOf(1, (h * scale).toInt())
    }

    /** Largest power-of-two BitmapFactory sample size that keeps the image at least [maxW]x[maxH]-ish. */
    fun sampleSize(w: Int, h: Int, maxW: Int = MAX_W, maxH: Int = MAX_H): Int {
        var s = 1
        while (w / (s * 2) >= maxW && h / (s * 2) >= maxH) s *= 2
        return s
    }
}

/** Makes a local poster for one file; returns the thumbnail value or null. Must not throw (except cancellation). */
fun interface PosterMaker {
    fun make(): String?
}
