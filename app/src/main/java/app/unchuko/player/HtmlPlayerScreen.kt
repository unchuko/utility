package app.unchuko.player

import android.annotation.SuppressLint
import android.app.Activity
import android.app.PictureInPictureParams
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.util.Rational
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.app.PictureInPictureModeChangedInfo
import androidx.core.util.Consumer
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.webkit.WebViewAssetLoader
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import app.unchuko.data.dao.LibraryDao
import app.unchuko.data.entities.LibraryItem
import app.unchuko.data.entities.MediaKind
import app.unchuko.design.UnchukoColors
import app.unchuko.design.UnchukoTheme
import app.unchuko.design.components.UButton
import app.unchuko.download.DownloadPaths
import app.unchuko.engine.siteDisplayName
import kotlinx.coroutines.flow.first
import app.unchuko.download.SubtitleStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import org.koin.compose.koinInject

private const val HOST = WebViewAssetLoader.DEFAULT_DOMAIN // appassets.androidplatform.net
private const val ORIGIN = "https://$HOST"
private const val PLAYER_URL = "$ORIGIN/assets/player/index.html"

/** What the Player route resolved the item to. */
private sealed interface PlayerTarget {
    data object Loading : PlayerTarget
    data object Missing : PlayerTarget
    data object Hidden : PlayerTarget
    data class Unsupported(val item: LibraryItem) : PlayerTarget
    data class Video(val item: LibraryItem) : PlayerTarget
}

/**
 * Player route: Audio items, and videos opened with [audioOnly], go to [PlayerController] (Media3) and Now
 * Playing; videos in a WebView-playable container open the HTML player; anything else offers "Open with…".
 */
@Composable
fun PlayerRoute(
    itemId: Long,
    audioOnly: Boolean,
    onClose: () -> Unit,
    onOpenNowPlaying: () -> Unit,
    fromHidden: Boolean = false,
) {
    val context = LocalContext.current
    val library: LibraryDao = koinInject()
    val controller: PlayerController = koinInject()
    var target by remember { mutableStateOf<PlayerTarget>(PlayerTarget.Loading) }

    LaunchedEffect(itemId, audioOnly) {
        val item = library.byId(itemId)
        target = when {
            item == null -> PlayerTarget.Missing
            playerRefuses(item.isHidden, fromHidden) -> PlayerTarget.Hidden
            // ExoPlayer handles audio (and the audio track of videos) more broadly than WebView.
            item.kind == MediaKind.Audio || audioOnly -> {
                controller.play(item, audioOnly = audioOnly, queue = musicQueue(library, item))
                onOpenNowPlaying()
                return@LaunchedEffect
            }
            !MediaFiles.isPlayable(MediaFiles.extensionOf(context, item)) -> PlayerTarget.Unsupported(item)
            else -> PlayerTarget.Video(item)
        }
    }

    when (val t = target) {
        PlayerTarget.Loading -> Box(Modifier.fillMaxSize().background(Color.Black))
        PlayerTarget.Missing -> PlayerMessageScreen("This item is no longer in your library", null, onClose)
        PlayerTarget.Hidden -> PlayerMessageScreen("This item is hidden", null, onClose)
        is PlayerTarget.Unsupported -> PlayerMessageScreen(
            "Can't play this format here",
            if (t.item.contentUri.startsWith("content://")) ({ openWith(context, t.item) }) else null,
            onClose,
        )
        is PlayerTarget.Video -> HtmlPlayerScreen(
            item = t.item,
            onAudioOnly = { item, positionMs ->
                controller.play(item, audioOnly = true, startMs = positionMs)
                onOpenNowPlaying()
            },
        )
    }
}

/** Hidden items only play when opened from Hidden items (the route's fromHidden flag). */
internal fun playerRefuses(isHidden: Boolean, fromHidden: Boolean): Boolean = isHidden && !fromHidden

/** Audio items play as a gapless queue: the chosen item, then the rest of the visible music library. */
private suspend fun musicQueue(library: LibraryDao, item: LibraryItem): List<LibraryItem> {
    if (item.kind != MediaKind.Audio || item.isHidden) return listOf(item)
    val all = library.observeVisible(MediaKind.Audio, null, null).first()
    val index = all.indexOfFirst { it.id == item.id }
    return if (index < 0) listOf(item) else all.drop(index) + all.take(index)
}

@Composable
private fun PlayerMessageScreen(message: String, onOpenWith: (() -> Unit)?, onClose: () -> Unit) {
    val colors = UnchukoTheme.colors
    BackHandler(onBack = onClose)
    Column(
        Modifier.fillMaxSize().background(colors.bg).windowInsetsPadding(WindowInsets.safeDrawing).padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(message, style = UnchukoTheme.type.headline, color = colors.label, textAlign = TextAlign.Center)
        if (onOpenWith != null) UButton(text = "Open with…", onClick = onOpenWith)
    }
}

private fun openWith(context: Context, item: LibraryItem) {
    val uri = Uri.parse(item.contentUri)
    val view = Intent(Intent.ACTION_VIEW)
        .setDataAndType(uri, context.contentResolver.getType(uri) ?: "*/*")
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    try {
        context.startActivity(Intent.createChooser(view, "Open with…").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: android.content.ActivityNotFoundException) {
        // No app can open it; nothing more to offer.
    }
}

/**
 * WebView host for `assets/player/index.html`. File and content access are off, no JS interface; the page and
 * media load only from the appassets origin; messages go through the `unchuko` web message listener.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun HtmlPlayerScreen(item: LibraryItem, onAudioOnly: (LibraryItem, Long) -> Unit) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() as? ComponentActivity }
    val library: LibraryDao = koinInject()
    val controller: PlayerController = koinInject()
    val colors = UnchukoTheme.colors
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentOnAudioOnly by rememberUpdatedState(onAudioOnly)

    val state = remember(item.id) { PlayerSession(item) }
    val subtitleStore: SubtitleStore = koinInject()
    var subtitles by remember(item.id) { mutableStateOf<List<PlayerCommands.Subtitle>?>(null) }
    LaunchedEffect(item.id) {
        // Ruling R24: VTT files kept in filesDir/subs, served at /subs/<id>/<lang>.
        subtitles = withContext(Dispatchers.IO) { subtitleStore.languages(item.id) }.map { lang ->
            PlayerCommands.Subtitle(label = subtitleLabel(lang), lang = lang, src = "$ORIGIN/subs/${item.id}/$lang")
        }
    }
    val subs = subtitles ?: run {
        Box(Modifier.fillMaxSize().background(Color.Black))
        return
    }

    val loadMessage = remember(item.id, colors, subs) {
        PlayerCommands.load(
            src = "$ORIGIN/media/${item.id}",
            startMs = ResumePolicy.startPositionMs(item.resumePositionMs, (item.durationSec ?: 0) * 1000L),
            title = item.title,
            meta = metaLine(item),
            chapters = emptyList(), // LibraryItem stores no chapters in v1
            subtitles = subs,
            colors = colors.toCss(),
            messaging = WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER),
        )
    }

    val onMessage: (PlayerMessage) -> Unit = { message ->
        when (message) {
            is PlayerMessage.Position -> {
                state.lastMs = message.ms
                controller.saveResume(item.id, message.ms)
            }
            PlayerMessage.Paused -> controller.saveResume(item.id, state.lastMs)
            PlayerMessage.Ended -> {
                state.lastMs = 0
                state.ended = true
                controller.saveResume(item.id, 0)
            }
            PlayerMessage.RequestPip -> activity?.enterPip()
            PlayerMessage.RequestAudioOnly -> {
                state.handedOff = true
                state.webView?.send(PlayerCommands.script("""{"type":"pause"}"""))
                currentOnAudioOnly(item, state.lastMs)
            }
        }
    }
    val currentOnMessage by rememberUpdatedState(onMessage)

    // PiP: hide the HTML controls; leaving the app (not into PiP) pauses the video.
    DisposableEffect(activity, lifecycleOwner) {
        val pipListener = Consumer<PictureInPictureModeChangedInfo> { info ->
            state.webView?.send(PlayerCommands.script(PlayerCommands.pip(info.isInPictureInPictureMode)))
            // PiP window dismissed (not expanded back): the activity is stopped, so stop the video too.
            if (!info.isInPictureInPictureMode && !lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                state.webView?.send(PlayerCommands.script("""{"type":"pause"}"""))
            }
        }
        activity?.addOnPictureInPictureModeChangedListener(pipListener)
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP && activity?.isInPictureInPictureMode != true) {
                state.webView?.send(PlayerCommands.script("""{"type":"pause"}"""))
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            activity?.removeOnPictureInPictureModeChangedListener(pipListener)
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    DisposableEffect(item.id) {
        onDispose {
            if (!state.ended && !state.handedOff && state.lastMs > 0) controller.saveResume(item.id, state.lastMs)
            state.webView?.apply {
                stopLoading()
                loadUrl("about:blank")
                destroy()
            }
            state.webView = null
        }
    }

    AndroidView(
        modifier = Modifier.fillMaxSize().background(Color.Black),
        factory = { ctx ->
            val loader = WebViewAssetLoader.Builder()
                .setDomain(HOST)
                .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(ctx))
                .build()
            val media = MediaPathHandler(ctx.contentResolver, { library.byId(it) }, DownloadPaths.hiddenDir(ctx), DownloadPaths.subsDir(ctx))
            WebView(ctx).apply {
                setBackgroundColor(android.graphics.Color.BLACK)
                keepScreenOn = true
                settings.apply {
                    javaScriptEnabled = true
                    allowFileAccess = false
                    allowContentAccess = false
                    mediaPlaybackRequiresUserGesture = false
                    domStorageEnabled = false
                    javaScriptCanOpenWindowsAutomatically = false
                    setSupportMultipleWindows(false)
                    setGeolocationEnabled(false)
                    mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    cacheMode = WebSettings.LOAD_NO_CACHE
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) safeBrowsingEnabled = false // local only
                }
                if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
                    WebViewCompat.addWebMessageListener(this, "unchuko", setOf(ORIGIN)) { _, message, origin, isMainFrame, _ ->
                        if (isMainFrame && origin.toString().trimEnd('/') == ORIGIN) {
                            message.data?.let(::parsePlayerMessage)?.let { currentOnMessage(it) }
                        }
                    }
                }
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                        !request.url.isAppAssets()

                    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                        val url = request.url
                        if (url.scheme == "blob" || url.scheme == "data") return null
                        if (!url.isAppAssets()) return blocked()
                        val path = url.path.orEmpty()
                        // Never let an exception escape into WebView's IO thread.
                        return try {
                            when {
                                path.startsWith("/media/") ->
                                    media.handle(path.removePrefix("/media/"), request.requestHeaders.orEmpty())
                                path.startsWith("/subs/") -> media.handleSubtitle(path.removePrefix("/subs/"))
                                else -> loader.shouldInterceptRequest(url) ?: blocked(404, "Not Found")
                            }
                        } catch (e: SecurityException) {
                            blocked(404, "Not Found")
                        } catch (e: IllegalStateException) {
                            blocked(500, "Internal Server Error")
                        } catch (e: IOException) {
                            blocked(500, "Internal Server Error")
                        } catch (e: IllegalArgumentException) {
                            blocked(404, "Not Found")
                        }
                    }

                    override fun onPageFinished(view: WebView, url: String) {
                        if (Uri.parse(url).isAppAssets() && !state.loaded) {
                            state.loaded = true
                            view.send(PlayerCommands.script(state.loadMessage))
                        }
                    }
                }
                state.webView = this
                state.loadMessage = loadMessage
                loadUrl(PLAYER_URL)
            }
        },
        update = { state.loadMessage = loadMessage },
    )
}

/** Mutable per-screen state shared between the WebView callbacks and Compose. */
private class PlayerSession(val item: LibraryItem) {
    var webView: WebView? = null
    var loadMessage: String = ""
    var loaded = false
    var lastMs: Long = item.resumePositionMs
    var ended = false
    var handedOff = false
}

private fun WebView.send(script: String) = post { evaluateJavascript(script, null) }

/** "en" → "English"; falls back to the code. */
private fun subtitleLabel(lang: String): String =
    Locale.forLanguageTag(lang).getDisplayLanguage(Locale.getDefault()).ifBlank { lang }

private fun Uri.isAppAssets() = scheme == "https" && host == HOST

private fun blocked(code: Int = 403, reason: String = "Forbidden") =
    WebResourceResponse("text/plain", "utf-8", code, reason, emptyMap(), ByteArrayInputStream(ByteArray(0)))

private fun Activity.enterPip() {
    val params = PictureInPictureParams.Builder().setAspectRatio(Rational(16, 9)).build()
    try {
        enterPictureInPictureMode(params)
    } catch (_: IllegalStateException) {
        // PiP unsupported or disabled by the user.
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/** "YouTube · <uploader> · 1080p · Saved Dec 2". */
internal fun metaLine(item: LibraryItem, locale: Locale = Locale.getDefault()): String = listOfNotNull(
    siteDisplayName(item.site),
    item.uploader?.takeIf { it.isNotBlank() },
    item.formatLabel.takeIf { it.isNotBlank() },
    "Saved " + SimpleDateFormat("MMM d", locale).format(Date(item.addedAt)),
).joinToString(" · ")

private fun Color.hex(): String = String.format(Locale.US, "#%06X", toArgb() and 0xFFFFFF)

private fun UnchukoColors.toCss(): Map<String, String> = mapOf(
    "bg" to bg.hex(), "surface" to surface.hex(), "surface2" to surface2.hex(), "fill" to fill.hex(),
    "label" to label.hex(), "label2" to label2.hex(), "label3" to label3.hex(), "separator" to separator.hex(),
    "accent" to accent.hex(), "onAccent" to onAccent.hex(),
)
