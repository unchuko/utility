package app.unchuko.download

import android.media.MediaMetadataRetriever
import android.util.Log
import java.io.File

/** Track inspection of a finished download (container header only, no decoding). */
object MediaTracks {
    /**
     * true = the file has a video track, false = audio only, null = can't tell (unreadable, unknown container).
     * Blocking I/O: call off the main thread, once per finished download.
     */
    fun hasVideoTrack(file: File): Boolean? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            when (retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO)) {
                "yes" -> true
                null -> if (retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes") false else null
                else -> false
            }
        } catch (e: Exception) {
            Log.w(DownloadWorker.LOG_TAG, "track probe failed for ${file.name}: ${e.javaClass.simpleName}")
            null
        } finally {
            try {
                retriever.release()
            } catch (e: Exception) {
                // release() can throw IOException on API 29+; nothing to do.
            }
        }
    }
}
