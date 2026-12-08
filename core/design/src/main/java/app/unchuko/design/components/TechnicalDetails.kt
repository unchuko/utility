package app.unchuko.design.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import app.unchuko.design.Spacing
import app.unchuko.design.UnchukoTheme

/**
 * "Technical details" for an error: collapsed by default; monospace and selectable when open, with Copy.
 * [detail] must already be redacted. [clipLabel] is the clipboard entry's label.
 */
@Composable
fun UTechnicalDetails(detail: String, clipLabel: String, modifier: Modifier = Modifier) {
    val colors = UnchukoTheme.colors
    val context = LocalContext.current
    var open by rememberSaveable { mutableStateOf(false) }
    Column(modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().clickable { open = !open }.padding(vertical = Spacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Technical details", style = UnchukoTheme.type.subheadEmphasized, color = colors.label2, modifier = Modifier.weight(1f))
            Text(if (open) "Hide" else "Show", style = UnchukoTheme.type.subhead, color = colors.accent)
        }
        if (open) {
            SelectionContainer(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 200.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(colors.fill)
                    .verticalScroll(rememberScrollState())
                    .padding(Spacing.md),
            ) {
                Text(detail, style = UnchukoTheme.type.footnote.copy(fontFamily = FontFamily.Monospace), color = colors.label)
            }
            Spacer(Modifier.height(Spacing.sm))
            UButton("Copy", onClickLabel = "Copy technical details", onClick = { copy(context, clipLabel, detail) }, style = UButtonStyle.Tinted, modifier = Modifier.fillMaxWidth())
        }
    }
}

private fun copy(context: Context, label: String, text: String) {
    context.getSystemService(ClipboardManager::class.java)
        ?.setPrimaryClip(ClipData.newPlainText(label, text))
}
