package app.unchuko.home

import androidx.activity.compose.ReportDrawnWhen
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.unchuko.data.entities.LibraryItem
import app.unchuko.design.components.CollapsingLargeTitleScaffold
import app.unchuko.design.UIcons
import app.unchuko.design.UnchukoTheme
import app.unchuko.design.components.UButton
import app.unchuko.design.components.UButtonStyle
import app.unchuko.design.components.UClipboardBanner
import app.unchuko.design.components.USearchField
import app.unchuko.design.components.spotlightTarget
import app.unchuko.onboarding.TIP_HOME_PASTE
import app.unchuko.design.components.USearchTrailing
import app.unchuko.engine.extractFirstUrl
import app.unchuko.engine.siteDisplayName
import app.unchuko.engine.siteKey
import app.unchuko.ui.CircleIconButton
import app.unchuko.ui.containHorizontalScroll
import app.unchuko.ui.LibraryCard
import app.unchuko.ui.LocalBottomInset
import app.unchuko.ui.LocalResumeGeneration
import app.unchuko.ui.SectionHeader
import app.unchuko.ui.VideoGrid
import app.unchuko.ui.shortUrl

/**
 * Figma "02 Home".
 * @param onOpenUrl opens the format sheet for a URL (Ruling R18).
 * @param readClipboard reads the clipboard text on an explicit user action (paste).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    vm: HomeViewModel,
    onOpenUrl: (String) -> Unit,
    onPlay: (Long) -> Unit,
    onSeeAll: () -> Unit,
    readClipboard: () -> String?,
) {
    val state by vm.state.collectAsStateWithLifecycle()
    // Time to full display (am start / macrobenchmark): Home's first real content, once the library has answered.
    ReportDrawnWhen { state.loaded }
    var pasteDialog by rememberSaveable { mutableStateOf(false) }
    var isRefreshing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    val open: (String) -> Unit = { url ->
        vm.onOpened(url)
        onOpenUrl(url)
    }

    // Once per ON_RESUME, after the window has focus (Android 10+ only lets a focused app read the
    // clipboard). Focus changes within one resume and Home re-entering composition don't re-check.
    val focused = LocalWindowInfo.current.isWindowFocused
    val resumeGeneration = LocalResumeGeneration.current
    LaunchedEffect(resumeGeneration, focused) { if (focused) vm.checkClipboard(resumeGeneration) }

    val scroll = rememberScrollState()
    PullToRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = {
            scope.launch {
                isRefreshing = true
                try {
                    val startTime = System.currentTimeMillis()
                    vm.checkClipboard()
                    // Keep refreshing indicator visible for at least 600ms
                    val elapsed = System.currentTimeMillis() - startTime
                    if (elapsed < 600) {
                        delay(600 - elapsed)
                    }
                } finally {
                    isRefreshing = false
                }
            }
        },
    ) {
        CollapsingLargeTitleScaffold(
            title = "Unchuko",
            scrollState = scroll,
            trailing = { CircleIconButton(UIcons.Plus, contentDescription = "Paste a link") { pasteDialog = true } },
            pinned = {
                USearchField(
                    value = state.query,
                    modifier = Modifier.spotlightTarget(TIP_HOME_PASTE),
                    onValueChange = { text -> vm.onQueryChange(text)?.let(open) },
                    trailing = USearchTrailing.Paste {
                        val text = readClipboard()
                        val url = text?.let(::extractFirstUrl)
                        when {
                            url != null -> open(url)
                            !text.isNullOrBlank() -> vm.onQueryChange(text)
                        }
                    },
                )
            },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(scroll)
                    .padding(start = 16.dp, end = 16.dp, top = 8.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                state.clipboardUrl?.let { url ->
                    UClipboardBanner(
                        title = "Link copied from ${siteDisplayName(siteKey(url))}",
                        subtitle = shortUrl(url),
                        onGet = { open(url) },
                        onDismiss = vm::dismissClipboard,
                    )
                }

                val typedUrl = extractFirstUrl(state.query)
                when {
                    typedUrl != null -> UButton(
                        text = "Get",
                        onClick = {
                            vm.clearQuery()
                            open(typedUrl)
                        },
                        style = UButtonStyle.Tinted,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    state.query.isNotBlank() -> VideoGrid(state.results, onClick = { onPlay(it.id) }, onClickLabel = "Play")
                    state.libraryEmpty -> EmptyState(onPaste = { pasteDialog = true })
                    else -> {
                        if (state.continueWatching.isNotEmpty()) {
                            CardSection("Continue watching", state.continueWatching, onSeeAll, onPlay)
                        }
                        if (state.recentlyAdded.isNotEmpty()) {
                            CardSection("Recently added", state.recentlyAdded, onSeeAll, onPlay)
                        }
                    }
                }

                Spacer(Modifier.height(LocalBottomInset.current))
            }
        }
    }

    if (pasteDialog) {
        PasteDialog(
            initial = remember { readClipboard()?.let(::extractFirstUrl).orEmpty() },
            onDismiss = { pasteDialog = false },
            onGet = { url ->
                pasteDialog = false
                open(url)
            },
            readClipboard = readClipboard,
        )
    }
}

@Composable
private fun CardSection(title: String, items: List<LibraryItem>, onSeeAll: () -> Unit, onPlay: (Long) -> Unit) {
    val listState = rememberLazyListState()
    var previousFirstId by remember { mutableStateOf<Long?>(null) }

    LaunchedEffect(items.firstOrNull()?.id) {
        val newFirstId = items.firstOrNull()?.id
        val wasAtStart = wasAtStartAfterInsert(
            previousFirstId,
            items.map { it.id },
            listState.firstVisibleItemIndex,
            listState.firstVisibleItemScrollOffset
        )
        if (shouldJumpToStart(previousFirstId, newFirstId, wasAtStart)) {
            listState.scrollToItem(0)
        }
        previousFirstId = newFirstId
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionHeader(title, action = "See all", onAction = onSeeAll)
        LazyRow(
            modifier = Modifier.containHorizontalScroll(),
            state = listState,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            contentPadding = PaddingValues(0.dp),
        ) {
            items(items, key = { it.id }) { item ->
                LibraryCard(item, width = 172.dp, onClick = { onPlay(item.id) }, onClickLabel = "Play")
            }
        }
    }
}

internal fun shouldJumpToStart(previousFirstId: Long?, newFirstId: Long?, wasAtStart: Boolean): Boolean {
    if (previousFirstId == null) return false
    if (previousFirstId == newFirstId) return false
    return wasAtStart
}

internal fun wasAtStartAfterInsert(
    previousFirstId: Long?,
    ids: List<Long>,
    firstVisibleIndex: Int,
    firstVisibleOffset: Int
): Boolean {
    if (previousFirstId == null) return true
    val anchorIndex = ids.indexOfFirst { it == previousFirstId }
    if (anchorIndex < 0) return false
    return firstVisibleIndex == anchorIndex && firstVisibleOffset == 0
}

@Composable
private fun EmptyState(onPaste: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 96.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            "Share a video from any app to get started",
            style = UnchukoTheme.type.body,
            color = UnchukoTheme.colors.label2,
            textAlign = TextAlign.Center,
        )
        UButton(
            text = "Paste a link",
            onClick = onPaste,
            style = UButtonStyle.Tinted,
            leadingIcon = UIcons.Clipboard,
            pill = true,
        )
    }
}

@Composable
private fun PasteDialog(
    initial: String,
    onDismiss: () -> Unit,
    onGet: (String) -> Unit,
    readClipboard: () -> String?,
) {
    var text by rememberSaveable { mutableStateOf(initial) }
    val url = extractFirstUrl(text)
    val colors = UnchukoTheme.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        title = { Text("Paste a link", style = UnchukoTheme.type.headline, color = colors.label) },
        text = {
            Row {
                USearchField(
                    value = text,
                    onValueChange = { text = it },
                    placeholder = "https://",
                    trailing = USearchTrailing.Paste { readClipboard()?.let { text = it } },
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { url?.let(onGet) }, enabled = url != null) {
                Text("Get", style = UnchukoTheme.type.headline, color = if (url != null) colors.accent else colors.label3)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", style = UnchukoTheme.type.body, color = colors.accent)
            }
        },
    )
}
