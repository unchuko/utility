package app.unchuko.downloads

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.unchuko.design.Spacing
import app.unchuko.design.UIcons
import app.unchuko.design.UnchukoTheme
import app.unchuko.design.components.UButton
import app.unchuko.design.components.UButtonStyle
import app.unchuko.design.components.USheet
import app.unchuko.design.components.UTechnicalDetails
import app.unchuko.download.ErrorCopy
import app.unchuko.engine.DownloadErrorKind
import app.unchuko.engine.siteDisplayName

/** "Tap for details" on a failed download: the friendly explanation, Try again, and the technical text. */
@Composable
fun FailureDetailsSheet(row: DownloadRow, onRetry: () -> Unit, onRemove: () -> Unit, onClose: () -> Unit) {
    val colors = UnchukoTheme.colors
    val kind = row.errorKind ?: DownloadErrorKind.Unknown
    // Vault rows mask their site everywhere else; keep it masked here too.
    val site = if (row.isHidden) "This site" else siteDisplayName(row.loginSite).ifBlank { "This site" }
    USheet(onDismiss = onClose, skipPartiallyExpanded = true) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = Spacing.xxl, vertical = Spacing.xxl),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                Modifier.size(60.dp).clip(RoundedCornerShape(18.dp)).background(colors.accentSoft),
                contentAlignment = Alignment.Center,
            ) {
                Icon(UIcons.Info, contentDescription = null, tint = colors.accent, modifier = Modifier.size(28.dp))
            }
            Spacer(Modifier.height(Spacing.lg))
            Text(ErrorCopy.sheetTitle(kind, site, row.loginSite.takeUnless { row.isHidden }), style = UnchukoTheme.type.title3, color = colors.label, textAlign = TextAlign.Center)
            ErrorCopy.sheetBody(kind, row.loginSite.takeUnless { row.isHidden }, site)?.let {
                Spacer(Modifier.height(Spacing.sm))
                Text(it, style = UnchukoTheme.type.subhead, color = colors.label2, textAlign = TextAlign.Center)
            }
            row.errorDetail?.takeIf { it.isNotBlank() }?.let {
                Spacer(Modifier.height(Spacing.lg))
                UTechnicalDetails(it, clipLabel = "Unchuko download error")
            }
            Spacer(Modifier.height(Spacing.xxl))
            if (ErrorCopy.canRetry(row.errorKind)) {
                UButton("Try again", onClick = { dismiss(onRetry) }, modifier = Modifier.fillMaxWidth())
            } else {
                // Removed / private: retrying can't help, so offer clearing it instead.
                UButton("Remove from Downloads", onClick = { dismiss(onRemove) }, style = UButtonStyle.Tinted, modifier = Modifier.fillMaxWidth())
            }
            Spacer(Modifier.height(Spacing.sm))
            UButton("Close", onClick = { dismiss() }, style = UButtonStyle.Plain, modifier = Modifier.fillMaxWidth())
        }
    }
}
