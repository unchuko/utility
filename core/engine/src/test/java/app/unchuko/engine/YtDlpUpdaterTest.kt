package app.unchuko.engine

import android.content.Context
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class YtDlpUpdaterTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun verifySha256AcceptsMatchingSum() {
        val file = tempFolder.newFile("yt-dlp")
        file.writeBytes("hello".toByteArray())

        val sumsText = "2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824  yt-dlp"

        val result = verifySha256(file, sumsText, "yt-dlp")
        assertTrue(result)
    }

    @Test
    fun verifySha256RejectsMismatch() {
        val file = tempFolder.newFile("yt-dlp")
        file.writeBytes("hello".toByteArray())

        val sumsText = "0000000000000000000000000000000000000000000000000000000000000000  yt-dlp"

        val result = verifySha256(file, sumsText, "yt-dlp")
        assertFalse(result)
    }

    @Test
    fun failedVerificationKeepsOldBinary() = runTest {
        val context = RuntimeEnvironment.getApplication()

        // Create a fake existing binary
        val existingBinaryPath = File(context.getNoBackupFilesDir(), "youtubedl-android/yt-dlp/yt-dlp")
        existingBinaryPath.parentFile?.mkdirs()
        existingBinaryPath.writeBytes("original".toByteArray())
        val originalBytes = existingBinaryPath.readBytes()

        // Store current prefs state
        val prefs = context.getSharedPreferences("youtubedl-android", Context.MODE_PRIVATE)
        prefs.edit().putString("dlpVersion", "old-version").apply()

        // Fake downloader that returns tampered bytes (not matching the declared hash)
        val fakeDownloader = object : ReleaseDownloader {
            override suspend fun fetchLatestRelease(): ReleaseInfo {
                return ReleaseInfo(
                    version = "2024.12.03",
                    name = "yt-dlp 2024.12.03",
                    ytDlpUrl = "https://github.com/yt-dlp/yt-dlp/releases/download/2024.12.03/yt-dlp",
                    sha256SumsUrl = "https://github.com/yt-dlp/yt-dlp/releases/download/2024.12.03/SHA2-256SUMS"
                )
            }

            override suspend fun downloadBytes(url: String): ByteArray {
                return when {
                    url.contains("SHA2-256SUMS") ->
                        "5891b5b522d5df086d0ff0b110fbd9d21bb4fc7163af34d08286a2e846f6be03  yt-dlp".toByteArray()
                    else ->
                        "tampered content".toByteArray() // Does NOT match the hash above
                }
            }
        }

        val updater = YtDlpUpdater(context, fakeDownloader)
        val outcome = updater.updateIfNewer()

        // Verification should fail, outcome should be Failed
        assertIs<UpdateOutcome.Failed>(outcome)

        // Original binary should be unchanged
        assertEquals(originalBytes.toList(), existingBinaryPath.readBytes().toList())

        // No temp file should remain
        val tempFile = File(existingBinaryPath.parentFile, "yt-dlp.download.tmp")
        assertFalse(tempFile.exists(), "Temp file should be deleted")

        // Preferences should be unchanged
        assertEquals("old-version", prefs.getString("dlpVersion", null))
    }

    @Test
    fun rejectsNonGithubAssetUrl() = runTest {
        val context = RuntimeEnvironment.getApplication()

        val downloadCalls = mutableListOf<String>()

        val fakeDownloader = object : ReleaseDownloader {
            override suspend fun fetchLatestRelease(): ReleaseInfo {
                return ReleaseInfo(
                    version = "2024.12.03",
                    name = "yt-dlp 2024.12.03",
                    ytDlpUrl = "https://evil.com/malware",
                    sha256SumsUrl = "https://github.com/yt-dlp/yt-dlp/releases/download/2024.12.03/SHA2-256SUMS"
                )
            }

            override suspend fun downloadBytes(url: String): ByteArray {
                downloadCalls.add(url)
                throw Exception("Should not reach download")
            }
        }

        val updater = YtDlpUpdater(context, fakeDownloader)
        val outcome = updater.updateIfNewer()

        // Outcome should be exactly Failed with "Invalid asset URL"
        assertIs<UpdateOutcome.Failed>(outcome)
        assertEquals("Invalid asset URL", outcome.reason)

        // No downloads should have occurred
        assertTrue(downloadCalls.isEmpty(), "downloadBytes should never be called, but was called with: $downloadCalls")
    }

    @Test
    fun progressLineFormatsFigmaStyle() {
        val result = formatProgressLine(42f, "downloading at 3.10MiB/s ETA 01:12", 72)
        assertEquals("42% · 3.1 MB/s · 1:12 left", result)
    }

    @Test
    fun negativeProgressOmitsPercent() {
        val result = formatProgressLine(-1f, "downloading at 512.0KiB/s", 30)
        assertEquals("512.0 KB/s · 0:30 left", result)
    }

    @Test
    fun updatesNeverOverlapAcrossInstances() = runTest {
        val context = RuntimeEnvironment.getApplication()
        context.getSharedPreferences("youtubedl-android", Context.MODE_PRIVATE)
            .edit().putString("dlpVersion", "same").commit()
        val active = java.util.concurrent.atomic.AtomicInteger(0)
        val maxActive = java.util.concurrent.atomic.AtomicInteger(0)
        val slowDownloader = object : ReleaseDownloader {
            override suspend fun fetchLatestRelease(): ReleaseInfo {
                maxActive.accumulateAndGet(active.incrementAndGet(), ::maxOf)
                Thread.sleep(150)
                active.decrementAndGet()
                return ReleaseInfo("same", "same", "https://github.com/yt-dlp/yt-dlp/releases/download/x/yt-dlp", "https://github.com/yt-dlp/yt-dlp/releases/download/x/SHA2-256SUMS")
            }

            override suspend fun downloadBytes(url: String): ByteArray = ByteArray(0)
        }

        val a = async { YtDlpUpdater(context, slowDownloader).updateIfNewer() }
        val b = async { YtDlpUpdater(context, slowDownloader).updateIfNewer() }

        assertIs<UpdateOutcome.UpToDate>(a.await())
        assertIs<UpdateOutcome.UpToDate>(b.await())
        assertEquals(1, maxActive.get())
    }
}
