package app.unchuko.sheet

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.unchuko.design.Spacing
import app.unchuko.design.UIcons
import app.unchuko.design.UnchukoTheme
import app.unchuko.design.components.UButton
import app.unchuko.design.components.UButtonStyle
import app.unchuko.design.components.UChip
import app.unchuko.design.components.UFormatRow
import app.unchuko.design.components.UGroup
import app.unchuko.design.components.UListRow
import app.unchuko.design.components.USeparator
import app.unchuko.design.components.USheet
import app.unchuko.design.components.UTechnicalDetails
import app.unchuko.design.components.glass
import app.unchuko.design.motion.UMotion
import app.unchuko.design.motion.fadeThrough
import app.unchuko.design.motion.orSnap
import app.unchuko.download.ErrorCopy
import app.unchuko.engine.DownloadErrorKind
import app.unchuko.engine.TrimRange
import app.unchuko.engine.detailLine
import app.unchuko.engine.formatSize
import app.unchuko.engine.label
import app.unchuko.engine.model.MediaInfo
import coil3.compose.AsyncImage
import kotlinx.coroutines.launch

/** Callbacks out of the sheet. Every one of them ends the sheet. */
class SheetActions(
    /** The sheet is gone (slid away, swiped, scrim or back). */
    val onClose: () -> Unit,
    /**
     * Everything is queued; called after the sheet has slid away (after [onClose]). Not called when the sheet was
     * already closing (Close, swipe or Back during the enqueue): [onClose] has then ended it, and the queued items
     * stay queued. [onClose] is the one callback a host can rely on to end the sheet.
     */
    val onQueued: () -> Unit,
    /** "Sign in to {site}" (login screen, by site key). */
    val onSignIn: (siteKey: String) -> Unit,
    /** "Import cookies file instead". */
    val onImportCookies: (siteKey: String) -> Unit,
)

private val SheetScrim = Color.Black.copy(alpha = 0.38f)

/** Figma "03 Share → Format sheet": shown over the app the link was shared from. */
@Composable
fun FormatSheet(vm: FormatSheetViewModel, actions: SheetActions) {
    val state by vm.state.collectAsStateWithLifecycle()
    USheet(onDismiss = actions.onClose, scrimColor = SheetScrim, skipPartiallyExpanded = true) {
        // Close and Download slide the sheet down first; sign-in hands over to the main app straight away.
        val sliding = remember(actions) {
            SheetActions(
                onClose = { dismiss() },
                onQueued = { dismiss(actions.onQueued) },
                onSignIn = actions.onSignIn,
                onImportCookies = actions.onImportCookies,
            )
        }
        val reduced = UnchukoTheme.reducedMotion
        // Loading → formats / playlist / error fades through while the sheet grows to the new height.
        AnimatedContent(
            targetState = SheetPhase.of(state),
            contentKey = { it::class },
            transitionSpec = {
                fadeThrough(reduced) using SizeTransform(clip = false) { _, _ ->
                    UMotion.standardTween<IntSize>(UMotion.MediumMillis).orSnap(reduced)
                }
            },
            label = "sheetPhase",
        ) { phase ->
            Column {
                when (phase) {
                    is SheetPhase.Error -> ErrorContent(phase.kind, state, vm, sliding)
                    SheetPhase.Loading -> Loading()
                    is SheetPhase.Playlist -> PlaylistPicker(vm, state, phase.info, sliding)
                    is SheetPhase.Formats -> Formats(vm, state, phase.info, sliding)
                }
            }
        }
    }
}

/** What the sheet shows. Holds its own data so a phase that is fading out never reads a newer state's nulls. */
internal sealed interface SheetPhase {
    data class Error(val kind: DownloadErrorKind) : SheetPhase
    data object Loading : SheetPhase
    data class Playlist(val info: MediaInfo) : SheetPhase
    data class Formats(val info: MediaInfo) : SheetPhase

    companion object {
        fun of(state: SheetState): SheetPhase {
            val info = state.info
            return when {
                state.error != null -> Error(state.error)
                state.loading || info == null -> Loading
                info.isPlaylist -> Playlist(info)
                else -> Formats(info)
            }
        }
    }
}

@Composable
private fun Loading() {
    Box(Modifier.fillMaxWidth().height(240.dp), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(color = UnchukoTheme.colors.accent)
    }
}

@Composable
internal fun SheetHeader(info: MediaInfo, siteName: String, onClose: () -> Unit, note: String? = null) {
    val colors = UnchukoTheme.colors
    val meta = listOfNotNull(
        siteName.ifBlank { info.site },
        info.durationSec?.let { FormatSheetViewModel.mss(it) },
        info.uploader,
    ).joinToString(" · ")
    Row(
        Modifier.fillMaxWidth().padding(start = Spacing.lg, end = Spacing.lg, top = Spacing.sm, bottom = Spacing.lg),
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
        verticalAlignment = Alignment.Top,
    ) {
        AsyncImage(
            model = info.thumbnailUrl,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(width = 104.dp, height = 58.dp).clip(RoundedCornerShape(10.dp)).background(colors.fill),
        )
        Column(Modifier.weight(1f)) {
            Text(info.title, style = UnchukoTheme.type.headline, color = colors.label)
            Spacer(Modifier.height(2.dp))
            Text(meta, style = UnchukoTheme.type.footnote, color = colors.label2)
            // Soft note only ("Already in your library"): downloading it again stays one tap away.
            note?.let {
                Spacer(Modifier.height(2.dp))
                Text(it, style = UnchukoTheme.type.footnote, color = colors.accent)
            }
        }
        CloseButton(onClose)
    }
}

@Composable
private fun CloseButton(onClose: () -> Unit) {
    val colors = UnchukoTheme.colors
    Box(
        Modifier.size(30.dp).clip(CircleShape).background(colors.fill).clickable(onClick = onClose),
        contentAlignment = Alignment.Center,
    ) {
        Icon(UIcons.Close, contentDescription = "Close", tint = colors.label2, modifier = Modifier.size(14.dp))
    }
}

@Composable
internal fun PresetChips(state: SheetState, onPick: (PresetChip) -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = Spacing.lg),
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        state.presetChips.forEach { chip ->
            UChip(label = chip.label, selected = chip == state.activeChip, onClick = { onPick(chip) })
        }
    }
}

@Composable
private fun ColumnScope.Formats(vm: FormatSheetViewModel, state: SheetState, info: MediaInfo, actions: SheetActions) {
    val scope = rememberCoroutineScope()
    LazyColumn(Modifier.weight(1f, fill = false)) {
        item { SheetHeader(info, state.siteName, actions.onClose, note = FormatSheetViewModel.alreadyHaveNote(state.alreadyHave)) }
        item {
            PresetChips(state, vm::applyPreset)
            Spacer(Modifier.height(Spacing.xl))
        }
        if (info.videoFormats.isNotEmpty()) {
            item {
                SheetGroup("VIDEO") {
                    info.videoFormats.forEachIndexed { i, f ->
                        if (i > 0) USeparator()
                        val key = RowKeys.video(f.formatId)
                        UFormatRow(
                            title = f.label(), detail = f.detailLine(), size = formatSize(f.sizeBytes),
                            selected = key in state.selected, onToggle = { vm.toggle(key) },
                            warning = if (key in state.unplayable) "Won't play on this phone" else null,
                        )
                    }
                }
            }
        }
        item {
            SheetGroup("AUDIO ONLY") {
                info.audioFormats.forEach { f ->
                    val key = RowKeys.audio(f.formatId)
                    UFormatRow(
                        title = listOfNotNull(f.codec, f.abrKbps?.let { "$it kbps" }).joinToString(" · "),
                        detail = f.ext.uppercase(),
                        size = formatSize(f.sizeBytes),
                        selected = key in state.selected, onToggle = { vm.toggle(key) },
                    )
                    USeparator()
                }
                UFormatRow(
                    title = "MP3 · ${FormatSheetViewModel.MP3_KBPS} kbps",
                    detail = "Converted · tagged with cover art",
                    size = formatSize(FormatSheetViewModel.mp3Size(info)),
                    selected = RowKeys.MP3 in state.selected, onToggle = { vm.toggle(RowKeys.MP3) },
                )
            }
        }
        item { Options(vm, state, info) }
        item { Spacer(Modifier.height(Spacing.lg)) }
    }
    ActionBar(
        title = state.summary,
        detail = state.sizeLine,
        detailIsWarning = !state.canDownload && state.selected.isNotEmpty(),
        button = "Download",
        enabled = state.canDownload && !state.submitting,
        onClick = { scope.launch { if (vm.download().isNotEmpty()) actions.onQueued() } },
    )
}

@Composable
internal fun SheetGroup(label: String, content: @Composable ColumnScope.() -> Unit) {
    UGroup(label = label, modifier = Modifier.padding(horizontal = Spacing.lg).padding(bottom = Spacing.xl), content = content)
}

@Composable
private fun Options(vm: FormatSheetViewModel, state: SheetState, info: MediaInfo) {
    var subsMenu by remember { mutableStateOf(false) }
    var trimOpen by remember { mutableStateOf(false) }
    val hasVideo = state.selected.any { it.startsWith("v:") }
    SheetGroup("OPTIONS") {
        Box {
            UListRow(
                title = "Subtitles",
                value = state.subtitlesLang ?: "Off",
                icon = UIcons.Subtitles,
                tileColor = Color(0xFF0A84FF),
                onClick = if (info.subtitleLangs.isEmpty()) null else ({ subsMenu = true }),
            )
            DropdownMenu(expanded = subsMenu, onDismissRequest = { subsMenu = false }) {
                DropdownMenuItem(text = { Text("Off") }, onClick = { vm.setSubtitles(null); subsMenu = false })
                info.subtitleLangs.forEach { lang ->
                    DropdownMenuItem(text = { Text(lang) }, onClick = { vm.setSubtitles(lang); subsMenu = false })
                }
            }
        }
        USeparator()
        val duration = info.durationSec
        UListRow(
            title = "Trim",
            value = state.trim?.let { "${FormatSheetViewModel.mss(it.startSec)} – ${FormatSheetViewModel.mss(it.endSec)}" } ?: "Full video",
            icon = UIcons.Scissors,
            tileColor = Color(0xFFFF9500),
            onClick = if (duration == null || duration <= 1) null else ({ trimOpen = !trimOpen }),
        )
        if (trimOpen && duration != null && duration > 1) {
            TrimSlider(duration, state.trim, vm::setTrim)
        }
        USeparator()
        UListRow(
            title = "Save to",
            value = if (hasVideo) "Movies/Unchuko" else "Music/Unchuko",
            icon = UIcons.Film,
            tileColor = Color(0xFF8E8E93),
        )
    }
}

/** Two-handle range over the duration; values shown as m:ss. Full range = no trim. */
@Composable
private fun TrimSlider(durationSec: Int, trim: TrimRange?, onChange: (TrimRange?) -> Unit) {
    val colors = UnchukoTheme.colors
    val start = (trim?.startSec ?: 0).toFloat()
    val end = (trim?.endSec ?: durationSec).toFloat()
    Column(Modifier.fillMaxWidth().padding(horizontal = Spacing.lg, vertical = Spacing.sm)) {
        RangeSlider(
            value = start..end,
            onValueChange = { r ->
                val s = r.start.toInt()
                val e = r.endInclusive.toInt().coerceAtLeast(s + 1)
                onChange(TrimRange(s, e))
            },
            valueRange = 0f..durationSec.toFloat(),
            colors = SliderDefaults.colors(
                thumbColor = colors.accent, activeTrackColor = colors.accent, inactiveTrackColor = colors.fill,
            ),
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(FormatSheetViewModel.mss(start.toInt()), style = UnchukoTheme.type.footnote, color = colors.label2)
            Text(FormatSheetViewModel.mss(end.toInt()), style = UnchukoTheme.type.footnote, color = colors.label2)
        }
    }
}

/** Glass action bar: summary + size line on the left, a Primary button on the right. */
@Composable
internal fun ActionBar(
    title: String,
    detail: String?,
    detailIsWarning: Boolean,
    button: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val colors = UnchukoTheme.colors
    Row(
        Modifier
            .fillMaxWidth()
            .glass(colors.glass, alpha = 0.85f, hairlineTop = true)
            .navigationBarsPadding()
            .padding(horizontal = Spacing.lg, vertical = Spacing.md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = UnchukoTheme.type.subheadEmphasized, color = colors.label)
            if (!detail.isNullOrEmpty()) {
                Text(detail, style = UnchukoTheme.type.footnote, color = if (detailIsWarning) colors.danger else colors.label2)
            }
        }
        UButton(text = button, onClick = onClick, enabled = enabled)
    }
}

/** Error kinds whose sheet has a single "Close" (nothing to retry or fix). */
private val CLOSE_ONLY_KINDS = setOf(DownloadErrorKind.NoMedia, DownloadErrorKind.Unavailable, DownloadErrorKind.DrmProtected)

/** Figma "11 Error · Needs sign-in"; other kinds use [ErrorCopy]. */
@Composable
internal fun ErrorContent(kind: DownloadErrorKind, state: SheetState, vm: FormatSheetViewModel, actions: SheetActions) {
    val colors = UnchukoTheme.colors
    val site = state.siteName.ifBlank { "This site" }
    val key = state.siteKey
    val title = ErrorCopy.sheetTitle(kind, site, key)
    val primary = ErrorCopy.sheetPrimary(kind, site)
    val body = state.errorBody ?: ErrorCopy.sheetBody(kind, key, site)
    Column(
        Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = Spacing.xxl, vertical = Spacing.xxl),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(60.dp).clip(RoundedCornerShape(18.dp)).background(colors.accentSoft),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                if (kind == DownloadErrorKind.NeedsLogin) UIcons.Lock else UIcons.Info,
                contentDescription = null, tint = colors.accent, modifier = Modifier.size(28.dp),
            )
        }
        Spacer(Modifier.height(Spacing.lg))
        Text(title, style = UnchukoTheme.type.title3, color = colors.label, textAlign = TextAlign.Center)
        if (body != null) {
            Spacer(Modifier.height(Spacing.sm))
            Text(body, style = UnchukoTheme.type.subhead, color = colors.label2, textAlign = TextAlign.Center)
        }
        state.errorDetail?.takeIf { it.isNotBlank() }?.let {
            Spacer(Modifier.height(Spacing.lg))
            UTechnicalDetails(it, clipLabel = "Unchuko link error")
        }
        Spacer(Modifier.height(Spacing.xxl))
        val full = Modifier.fillMaxWidth()
        val onPrimary: (() -> Unit)? = when (kind) {
            DownloadErrorKind.NeedsLogin -> key?.let { k -> { actions.onSignIn(k) } }
            DownloadErrorKind.ExtractorOutdated -> vm::updateAndRetry
            DownloadErrorKind.Network, DownloadErrorKind.Unknown -> vm::retry
            DownloadErrorKind.NoMedia, DownloadErrorKind.Unavailable, DownloadErrorKind.DrmProtected -> actions.onClose
            else -> null
        }
        if (primary != null && onPrimary != null) {
            UButton(primary, onClick = onPrimary, modifier = full)
            Spacer(Modifier.height(Spacing.sm))
        }
        if (kind == DownloadErrorKind.NeedsLogin && key != null) {
            UButton("Import cookies file instead", onClick = { actions.onImportCookies(key) }, style = UButtonStyle.Tinted, modifier = full)
            Spacer(Modifier.height(Spacing.sm))
        }
        // These kinds' primary is already "Close"; a second dismiss button would be noise.
        if (kind !in CLOSE_ONLY_KINDS) {
            UButton("Not now", onClick = actions.onClose, style = UButtonStyle.Plain, modifier = full)
        }
    }
}
