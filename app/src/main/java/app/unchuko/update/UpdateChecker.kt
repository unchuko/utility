package app.unchuko.update

import app.unchuko.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

/** A published Unchuko release: [version] without the leading "v", [url] = its github.com release page. */
data class Release(val version: String, val url: String)

/** The only endpoint the app-update check talks to (https, api.github.com). */
fun latestReleaseUrl(owner: String, repo: String = BuildConfig.GITHUB_REPO): HttpUrl =
    HttpUrl.Builder()
        .scheme("https")
        .host("api.github.com")
        .addPathSegments("repos")
        .addPathSegment(owner)
        .addPathSegment(repo)
        .addPathSegments("releases/latest")
        .build()

/**
 * Semantic comparison of dotted numeric versions; a leading "v"/"V" and any "-suffix"/"+build" are ignored,
 * missing parts count as 0 ("1.0" == "1.0.0").
 */
fun isNewer(remote: String, local: String): Boolean {
    val r = versionParts(remote)
    val l = versionParts(local)
    for (i in 0 until maxOf(r.size, l.size)) {
        val a = r.getOrElse(i) { 0 }
        val b = l.getOrElse(i) { 0 }
        if (a != b) return a > b
    }
    return false
}

private fun versionParts(v: String): List<Int> =
    v.trim().removePrefix("v").removePrefix("V")
        .substringBefore('-').substringBefore('+')
        .split('.')
        .map { part -> part.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }

/**
 * Reads the latest GitHub release of `<owner>/<repo>`. Only opens the release page (never installs);
 * Android's signature check and Obtainium handle installs.
 */
class UpdateChecker internal constructor(
    http: OkHttpClient,
    private val currentVersion: String,
    private val endpoint: HttpUrl,
) {
    constructor(http: OkHttpClient, currentVersion: String, owner: String = BuildConfig.GITHUB_OWNER) :
        this(http, currentVersion, latestReleaseUrl(owner))

    // Never downgrade a redirect from https to http.
    private val http = http.newBuilder().followSslRedirects(false).build()

    /** The latest release, or null when offline, on an HTTP error or an unexpected body. */
    suspend fun latest(): Release? = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(endpoint)
            .header("Accept", "application/vnd.github+json")
            .build()
        try {
            http.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@withContext null
                val body = response.body?.string() ?: return@withContext null
                val json = JSON.decodeFromString(GitHubRelease.serializer(), body)
                val page = json.htmlUrl.toHttpUrlOrNull()
                // The page is opened with ACTION_VIEW: only an https github.com URL is acceptable.
                if (page == null || !page.isHttps || page.host != "github.com") return@withContext null
                val version = json.tagName.trim().removePrefix("v").removePrefix("V")
                if (version.isEmpty()) return@withContext null
                Release(version, page.toString())
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            null
        } catch (e: SerializationException) {
            null
        } catch (e: IllegalArgumentException) {
            null
        }
    }

    /** True when [release] is newer than the installed version. */
    fun isUpdate(release: Release): Boolean = isNewer(release.version, currentVersion)

    @Serializable
    private data class GitHubRelease(
        @SerialName("tag_name") val tagName: String,
        @SerialName("html_url") val htmlUrl: String,
    )

    private companion object {
        val JSON = Json { ignoreUnknownKeys = true }
    }
}

/** Default production client for the update check. */
fun updateCheckerClient(): OkHttpClient = OkHttpClient.Builder().followSslRedirects(false).build()
