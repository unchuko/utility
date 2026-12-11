package app.unchuko.login

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.net.http.SslError
import android.webkit.CookieManager
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.UserAgentMetadata
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import app.unchuko.data.dao.SiteDao
import app.unchuko.data.entities.SignedInSite
import app.unchuko.data.vault.CookieVault
import app.unchuko.design.UnchukoTheme
import app.unchuko.design.components.UButton
import app.unchuko.design.components.UButtonStyle
import app.unchuko.ui.LocalSnackbar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.webkit.WebResourceResponse
import android.webkit.WebViewDatabase
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.unchuko.lock.LockController
import app.unchuko.lock.LockStatus
import java.io.ByteArrayInputStream
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.ProviderException

/**
 * Hardened sign-in WebView for one allow-listed site (spec §6). On "Done" the site's cookies move into the
 * encrypted [CookieVault]; then the WebView's own (unencrypted) cookies, web storage, cache, history and HTTP-auth
 * store are wiped. They are wiped on leaving the screen too, whether or not anything was saved.
 * The WebView is only created while the app is unlocked.
 * [onSignedIn] replaces [onClose] only after the cookies were saved to the vault; Back / Close / a failed save
 * still go through [onClose] (or stay on the screen).
 */
@Composable
fun LoginScreen(domain: String, onClose: () -> Unit, onSignedIn: () -> Unit = onClose) {
    // Defence in depth: the route is reachable from an exported activity's extra; re-check here.
    val site = remember(domain) { loginSiteFor(domain) }
    if (site == null) {
        UnsupportedSite(onClose)
        return
    }
    val context = LocalContext.current
    val vault = koinInject<CookieVault>()
    val sites = koinInject<SiteDao>()
    val lock = koinInject<LockController>()
    val status by lock.status.collectAsStateWithLifecycle()
    val snackbar = LocalSnackbar.current
    val scope = rememberCoroutineScope()
    var webView by remember { mutableStateOf<WebView?>(null) }
    var saving by remember { mutableStateOf(false) }
    var rendererGone by remember { mutableStateOf(false) }
    var startFailed by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }

    DisposableEffect(Unit) {
        onDispose {
            val w = webView
            webView = null
            wipeWebViewState(context, w)
            w?.let(::destroyWebView)
        }
    }

    BackHandler {
        val w = webView
        if (w != null && w.canGoBack()) w.goBack() else onClose()
    }

    val colors = UnchukoTheme.colors
    Column(Modifier.fillMaxSize().background(colors.bg)) {
        Row(
            Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.statusBars)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(site.label, style = UnchukoTheme.type.headline, color = colors.label)
            UButton(
                text = "Done",
                style = UButtonStyle.Primary,
                enabled = !saving,
                onClick = {
                    val lines = try {
                        captureCookies(site.domain)
                    } catch (_: IllegalStateException) {
                        null // WebView provider unavailable
                    }
                    if (lines != null && lines.isEmpty()) {
                        scope.launch { snackbar.showSnackbar("Nothing to save yet — sign in first") }
                        return@UButton
                    }
                    saving = true
                    scope.launch {
                        var saved = false
                        try {
                            if (lines != null) {
                                withContext(Dispatchers.IO) {
                                    vault.put(site.domain, lines)
                                    sites.upsert(SignedInSite(site.domain, site.label, System.currentTimeMillis()))
                                }
                                saved = true
                            }
                        } catch (_: GeneralSecurityException) {
                        } catch (_: ProviderException) { // Keystore failures on some devices
                        } catch (_: IOException) {
                        } catch (_: IllegalStateException) {
                        } finally {
                            wipeWebViewState(context, webView)
                            saving = false
                        }
                        if (saved) {
                            onSignedIn()
                        } else {
                            snackbar.showSnackbar("Couldn't save sign-in")
                        }
                    }
                },
            )
        }
        when {
            rendererGone -> RendererGone(onRetry = {
                rendererGone = false
                attempt++
            })
            startFailed -> RendererGone(title = "Couldn't open the sign-in page", onRetry = {
                startFailed = false
                attempt++
            })
            // Never start loading the site behind the lock screen.
            webView == null && status != LockStatus.Unlocked -> Box(Modifier.fillMaxSize())
            else -> key(attempt) {
                AndroidView(
                    modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.navigationBars),
                    factory = { ctx ->
                        try {
                            createLoginWebView(ctx, site, onRendererGone = { dead ->
                                if (webView === dead) webView = null
                                (dead.parent as? ViewGroup)?.removeView(dead)
                                destroyWebView(dead)
                                rendererGone = true
                            }).also { webView = it }
                        } catch (_: IOException) {
                            // No marker, no WebView: the next start could not know to wipe its cookies.
                            startFailed = true
                            View(ctx)
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun RendererGone(title: String = "The sign-in page stopped working", onRetry: () -> Unit) {
    val colors = UnchukoTheme.colors
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(title, style = UnchukoTheme.type.headline, color = colors.label)
            UButton("Retry", onClick = onRetry, style = UButtonStyle.Tinted)
        }
    }
}

@Composable
private fun UnsupportedSite(onClose: () -> Unit) {
    val colors = UnchukoTheme.colors
    Box(Modifier.fillMaxSize().background(colors.bg).padding(24.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("Sign-in isn't available for this site", style = UnchukoTheme.type.headline, color = colors.label)
            UButton("Close", onClick = onClose, style = UButtonStyle.Tinted)
        }
    }
}

/** Reads the site's cookies from the WebView store (bare and www. origins) as Netscape lines; "" if none. */
private fun captureCookies(domain: String): String {
    val cm = CookieManager.getInstance()
    val seen = LinkedHashMap<String, String>()
    listOf("https://$domain", "https://www.$domain").forEach { origin ->
        cm.getCookie(origin)?.split(';')?.map { it.trim() }?.filter { it.isNotEmpty() }?.forEach { pair ->
            val name = pair.substringBefore('=')
            if (name !in seen) seen[name] = pair
        }
    }
    if (seen.isEmpty()) return ""
    return CookieImporter.fromWebView(seen.values.joinToString("; "), domain, System.currentTimeMillis() / 1000)
}

/**
 * App start: wipes WebView's cookie jar only if a sign-in WebView may have left cookies there since the last wipe
 * ([WebViewCookieMarker]), so a normal start never loads the WebView provider. Main thread (needs a Looper).
 */
fun wipeLeftoverLoginCookies(context: Context) {
    WebViewCookieMarker.wipeIfNeeded(WebViewCookieMarker.dir(context)) { done ->
        try {
            val cm = CookieManager.getInstance()
            cm.removeAllCookies {
                cm.flush()
                done(true)
            }
        } catch (_: RuntimeException) {
            done(false) // WebView provider missing/updating: keep the marker, retry next start.
        }
    }
}

/** Wipes WebView's cookie jar only. */
private fun wipeWebViewCookies() {
    CookieManager.getInstance().apply {
        removeAllCookies(null)
        flush()
    }
}

/** Leaves nothing in WebView's own unencrypted stores (cookies, web storage, HTTP auth, and [view]'s cache/history). */
private fun wipeWebViewState(context: Context, view: WebView?) {
    try {
        wipeWebViewCookies()
        WebStorage.getInstance().deleteAllData()
        WebViewDatabase.getInstance(context).clearHttpAuthUsernamePassword()
        view?.clearCache(true)
        view?.clearHistory()
    } catch (_: RuntimeException) {
        // WebView provider missing/updating: nothing was stored by it either.
    }
}

private fun destroyWebView(view: WebView) {
    (view.webViewClient as? LoginWebViewClient)?.alive = false
    view.stopLoading()
    view.destroy()
}

@SuppressLint("SetJavaScriptEnabled") // Sign-in pages need JS; there is no JS interface and no app content.
private fun createLoginWebView(context: Context, site: LoginSite, onRendererGone: (WebView) -> Unit): WebView {
    // Durable marker before this WebView can store any cookie: if the process dies while it is open, the next start
    // wipes the jar. No marker (IOException), no WebView: the caller shows an error instead.
    WebViewCookieMarker.markUsed(WebViewCookieMarker.dir(context))
    wipeWebViewState(context, null) // start clean: no leftovers from an earlier session
    return WebView(context).apply {
        settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            setSupportMultipleWindows(false)
            javaScriptCanOpenWindowsAutomatically = false
            setGeolocationEnabled(false)
            safeBrowsingEnabled = true
            cacheMode = WebSettings.LOAD_NO_CACHE
            // Sites refuse sign-in from embedded WebViews ("; wv" / "Version/4.0"): present as plain Chrome.
            userAgentString = chromeUserAgent(userAgentString)
        }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.USER_AGENT_METADATA)) {
            WebSettingsCompat.setUserAgentMetadata(settings, chromeUaMetadata(settings.userAgentString))
        }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            WebViewCompat.addDocumentStartJavaScript(this, CHROME_STUB_JS, originRules(site))
        }
        CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
        webChromeClient = object : WebChromeClient() {
            override fun onPermissionRequest(request: PermissionRequest) = request.deny()
        }
        webViewClient = LoginWebViewClient(site, onRendererGone)
        loadUrl(site.startUrl)
    }
}

private class LoginWebViewClient(
    private val site: LoginSite,
    private val onRendererGone: (WebView) -> Unit,
) : WebViewClient() {
    /** False once the WebView is destroyed: posted main-thread work must not touch it. */
    @Volatile var alive = true
    @Volatile private var lastAllowedUrl: String = site.startUrl
    private var lastBlockAt = 0L // main thread only
    private val main = Handler(Looper.getMainLooper())

    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
        val uri = request.url
        val scheme = uri.scheme?.lowercase()
        if (scheme == "https" && isAllowedHost(site.domain, uri.host)) return false
        // Top-level links elsewhere go to the system browser; the WebView stays put. Sub-frames are just blocked.
        if (request.isForMainFrame && (scheme == "https" || scheme == "http")) openInBrowser(view.context, uri)
        return true
    }

    override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) {
        val uri = Uri.parse(url)
        if (!blocksMainFrame(site.domain, uri.scheme, uri.host, isForMainFrame = true)) lastAllowedUrl = url
    }

    /**
     * Main-frame guard (WebView thread). POST form submissions never reach shouldOverrideUrlLoading, so an
     * off-list or non-https top-level load is answered with an empty 403 here; the URL goes to the browser
     * (https only) and the WebView goes back to the last allowed page.
     */
    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
        val uri = request.url
        if (!blocksMainFrame(site.domain, uri.scheme, uri.host, request.isForMainFrame)) return null
        val context = view.context.applicationContext
        val back = lastAllowedUrl
        main.post {
            if (!alive) return@post
            val now = SystemClock.elapsedRealtime()
            // A page that keeps auto-submitting off-list must not spam the browser or loop reloads.
            if (now - lastBlockAt < BLOCK_DEBOUNCE_MS) return@post
            lastBlockAt = now
            if (uri.scheme.equals("https", ignoreCase = true)) openInBrowser(context, uri)
            view.loadUrl(back)
        }
        return WebResourceResponse("text/plain", "utf-8", 403, "Forbidden", emptyMap(), ByteArrayInputStream(ByteArray(0)))
    }

    override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
        handler.cancel()
    }

    override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
        // Don't take the app down with the renderer: destroy this WebView and let the screen offer Retry.
        alive = false
        onRendererGone(view)
        return true
    }

    companion object {
        const val BLOCK_DEBOUNCE_MS = 3_000L
    }
}

private fun openInBrowser(context: Context, uri: Uri) {
    val intent = Intent(Intent.ACTION_VIEW, uri)
        .addCategory(Intent.CATEGORY_BROWSABLE)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        // No browser: nothing to do.
    }
}

/** Origin rules: each allowed host d and its subdomains (https only); the stub never runs anywhere else. */
private fun originRules(site: LoginSite): Set<String> =
    site.hosts.flatMap { listOf("https://$it", "https://*.$it") }.toSet()

/**
 * The only injected script. Defines an empty `window.chrome` (as desktop/mobile Chrome has) so sign-in pages
 * don't treat the WebView as an embedded browser. It reads nothing and makes no network requests.
 */
private const val CHROME_STUB_JS = """(function () {
  if (typeof window.chrome === 'undefined') {
    Object.defineProperty(window, 'chrome', {
      value: { app: { isInstalled: false }, runtime: {} },
      writable: true, configurable: true, enumerable: true
    });
  }
})();"""

internal fun chromeUserAgent(webViewUa: String): String =
    webViewUa.replace("; wv)", ")").replace(Regex("""Version/\d+(\.\d+)* """), "")

private fun chromeUaMetadata(ua: String): UserAgentMetadata {
    val full = Regex("""Chrome/([\d.]+)""").find(ua)?.groupValues?.get(1) ?: "120.0.0.0"
    val major = full.substringBefore('.')
    fun brands(version: String) = listOf(
        UserAgentMetadata.BrandVersion.Builder().setBrand("Chromium").setMajorVersion(major).setFullVersion(version).build(),
        UserAgentMetadata.BrandVersion.Builder().setBrand("Google Chrome").setMajorVersion(major).setFullVersion(version).build(),
        UserAgentMetadata.BrandVersion.Builder().setBrand("Not_A Brand").setMajorVersion("99").setFullVersion("99.0.0.0").build(),
    )
    return UserAgentMetadata.Builder()
        .setBrandVersionList(brands(full))
        .setFullVersion(full)
        .setPlatform("Android")
        .setMobile(true)
        .build()
}
