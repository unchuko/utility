package app.unchuko.download

import app.unchuko.engine.DownloadRequest
import app.unchuko.engine.model.MediaInfo

/** The one thing the format sheet needs from [DownloadQueue]; a seam for tests. */
interface Enqueuer {
    /** Queues one download. `request.outputDir` is ignored: the worker assigns the staging dir. */
    suspend fun enqueue(info: MediaInfo, request: DownloadRequest): Long
}
