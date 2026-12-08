package app.unchuko.engine

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

sealed interface UpdateOutcome {
    data object UpToDate : UpdateOutcome
    data class Updated(val version: String) : UpdateOutcome
    data class Failed(val reason: String) : UpdateOutcome
}

data class ReleaseInfo(
    val version: String,
    val name: String,
    val ytDlpUrl: String,
    val sha256SumsUrl: String
)

interface ReleaseDownloader {
    suspend fun fetchLatestRelease(): ReleaseInfo
    suspend fun downloadBytes(url: String): ByteArray
}

class YtDlpUpdater(
    private val context: Context,
    private val downloader: ReleaseDownloader
) {
    private val prefs: SharedPreferences
        get() = context.getSharedPreferences("youtubedl-android", Context.MODE_PRIVATE)

    companion object {
        /** Process-wide: Settings, the format sheet and the daily check never install at the same time. */
        private val updateMutex = Mutex()
    }

    suspend fun updateIfNewer(): UpdateOutcome = updateMutex.withLock { install() }

    private suspend fun install(): UpdateOutcome = withContext(Dispatchers.IO) {
        try {
            val release = downloader.fetchLatestRelease()
            val currentVersion = prefs.getString("dlpVersion", null)

            if (currentVersion == release.version) {
                return@withContext UpdateOutcome.UpToDate
            }

            // Validate asset URLs BEFORE any download
            if (!isValidGitHubAssetUrl(release.ytDlpUrl) || !isValidGitHubAssetUrl(release.sha256SumsUrl)) {
                return@withContext UpdateOutcome.Failed("Invalid asset URL")
            }

            // Install to the same location youtubedl-android uses
            val installDir = File(context.getNoBackupFilesDir(), "youtubedl-android/yt-dlp")
            installDir.mkdirs()

            // Download to temp file inside installDir
            val tempFile = File(installDir, "yt-dlp.download.tmp")
            try {
                // Download both the binary and the SHA sums
                val ytDlpBytes = downloader.downloadBytes(release.ytDlpUrl)
                val sumsText = downloader.downloadBytes(release.sha256SumsUrl).decodeToString()

                tempFile.writeBytes(ytDlpBytes)

                // Verify SHA-256
                if (!verifySha256(tempFile, sumsText, "yt-dlp")) {
                    tempFile.delete()
                    return@withContext UpdateOutcome.Failed("SHA-256 verification failed")
                }

                // Set executable
                if (!tempFile.setExecutable(true)) {
                    tempFile.delete()
                    return@withContext UpdateOutcome.Failed("Failed to set executable bit")
                }

                // Atomic move to final location
                val binaryFile = File(installDir, "yt-dlp")
                try {
                    Files.move(
                        tempFile.toPath(),
                        binaryFile.toPath(),
                        StandardCopyOption.ATOMIC_MOVE,
                        StandardCopyOption.REPLACE_EXISTING
                    )
                } catch (e: Exception) {
                    // Fallback to renameTo
                    if (!tempFile.renameTo(binaryFile)) {
                        tempFile.delete()
                        return@withContext UpdateOutcome.Failed("Failed to install binary")
                    }
                }

                // The new zipapp is runnable now; switch to an extracted tree for cached bytecode (it falls back
                // to the zipapp on failure). Old trees stay until the next engine init: a running download may
                // still import from one.
                YtDlpBytecode(installDir).prepare(deleteOld = false)

                // Update preferences only after successful install
                prefs.edit()
                    .putString("dlpVersion", release.version)
                    .putString("dlpVersionName", release.name)
                    .apply()

                UpdateOutcome.Updated(release.version)
            } catch (e: CancellationException) {
                tempFile.delete()
                throw e
            } catch (e: Exception) {
                tempFile.delete()
                UpdateOutcome.Failed("Installation failed: ${e.message}")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            UpdateOutcome.Failed("Update failed: ${e.message}")
        }
    }

    private fun isValidGitHubAssetUrl(url: String): Boolean {
        return url.startsWith("https://github.com/yt-dlp/yt-dlp/releases/download/")
    }
}

class GitHubReleaseDownloader(private val http: OkHttpClient) : ReleaseDownloader {

    companion object {
        fun createDefaultClient(): OkHttpClient {
            return OkHttpClient.Builder()
                .followRedirects(true)
                .followSslRedirects(false)
                .build()
        }
    }
    override suspend fun fetchLatestRelease(): ReleaseInfo = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url("https://api.github.com/repos/yt-dlp/yt-dlp/releases/latest")
            .build()

        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw Exception("GitHub API returned ${response.code}")
            }

            val body = response.body ?: throw Exception("Empty response body")
            val json = JSONObject(body.string())
            val version = json.getString("tag_name")
            val name = json.getString("name")
            val assets = json.getJSONArray("assets")

            var ytDlpUrl: String? = null
            var sha256SumsUrl: String? = null

            for (i in 0 until assets.length()) {
                val asset = assets.getJSONObject(i)
                val assetName = asset.getString("name")
                val downloadUrl = asset.getString("browser_download_url")

                when (assetName) {
                    "yt-dlp" -> ytDlpUrl = downloadUrl
                    "SHA2-256SUMS" -> sha256SumsUrl = downloadUrl
                }
            }

            if (ytDlpUrl == null || sha256SumsUrl == null) {
                throw Exception("Required assets not found in release")
            }

            // Validate URLs
            if (!isValidGitHubAssetUrl(ytDlpUrl) || !isValidGitHubAssetUrl(sha256SumsUrl)) {
                throw Exception("Invalid asset URL")
            }

            ReleaseInfo(version, name, ytDlpUrl, sha256SumsUrl)
        }
    }

    override suspend fun downloadBytes(url: String): ByteArray = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(url).build()

        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw Exception("Download failed: ${response.code}")
            }

            val body = response.body ?: throw Exception("Empty response body")
            body.bytes()
        }
    }

    private fun isValidGitHubAssetUrl(url: String): Boolean {
        return url.startsWith("https://github.com/yt-dlp/yt-dlp/releases/download/")
    }
}

fun verifySha256(file: File, sumsText: String, assetName: String): Boolean {
    // Compute SHA-256 of the file
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val buffer = ByteArray(8192)
        var read = input.read(buffer)
        while (read > 0) {
            digest.update(buffer, 0, read)
            read = input.read(buffer)
        }
    }

    val computedHash = digest.digest().joinToString("") { "%02x".format(it) }

    // Find the expected hash in the sums text
    val lines = sumsText.lines()
    for (line in lines) {
        val parts = line.trim().split(Regex("\\s+"), limit = 2)
        if (parts.size == 2 && parts[1] == assetName) {
            val expectedHash = parts[0]
            return computedHash.equals(expectedHash, ignoreCase = true)
        }
    }

    return false
}
