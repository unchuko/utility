package app.unchuko.engine

import app.unchuko.engine.model.MediaInfo
import java.util.concurrent.ConcurrentLinkedQueue

data class DownloadCall(
    val taskKey: String,
    val request: DownloadRequest,
    val ytDlpArgs: List<String>,
    val cookiesPath: String?
)

data class FetchInfoCall(
    val url: String,
    val cookiesPath: String?
)

class FakeMediaEngine : MediaEngine {
    private val infoMap = mutableMapOf<String, MediaInfo>()
    private val downloadQueue = ConcurrentLinkedQueue<Result<String>>()
    private val _downloadCalls = mutableListOf<DownloadCall>()
    private val _fetchInfoCalls = mutableListOf<FetchInfoCall>()
    private val _cancelledTaskKeys = mutableListOf<String>()

    var ytDlpVersionValue: String? = null
    var initCalled = false

    val downloadCalls: List<DownloadCall> get() = _downloadCalls.toList()
    val fetchInfoCalls: List<FetchInfoCall> get() = _fetchInfoCalls.toList()
    val cancelledTaskKeys: List<String> get() = _cancelledTaskKeys.toList()

    fun setInfoFor(url: String, info: MediaInfo) {
        infoMap[url] = info
    }

    fun enqueueDownloadResult(result: Result<String>) {
        downloadQueue.add(result)
    }

    fun reset() {
        infoMap.clear()
        downloadQueue.clear()
        _downloadCalls.clear()
        _fetchInfoCalls.clear()
        _cancelledTaskKeys.clear()
        ytDlpVersionValue = null
        initCalled = false
    }

    override suspend fun init() {
        initCalled = true
    }

    override suspend fun fetchInfo(url: String, cookiesPath: String?): MediaInfo {
        _fetchInfoCalls.add(FetchInfoCall(url, cookiesPath))

        return infoMap[url]
            ?: throw EngineFailure(DownloadErrorKind.Unknown, "No preset info for $url")
    }

    override suspend fun download(
        taskKey: String,
        request: DownloadRequest,
        onProgress: (Float, String) -> Unit
    ): Result<String> {
        val ytDlpArgs = YtDlpArgs.build(request)

        _downloadCalls.add(
            DownloadCall(
                taskKey = taskKey,
                request = request,
                ytDlpArgs = ytDlpArgs,
                cookiesPath = request.cookiesPath
            )
        )

        // Simulate progress
        onProgress(0.5f, "50% · 1.2 MB/s · 0:30 left")
        onProgress(1.0f, "100%")

        val result = downloadQueue.poll()
            ?: Result.failure(EngineFailure(DownloadErrorKind.Unknown, "No queued result"))

        return result
    }

    override fun cancel(taskKey: String) {
        _cancelledTaskKeys.add(taskKey)
    }

    override fun ytDlpVersion(): String? = ytDlpVersionValue
}
