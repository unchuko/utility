package app.unchuko.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.unit.dp
import app.unchuko.design.UIcons
import app.unchuko.design.UnchukoTheme
import app.unchuko.ui.LargeTitleHeader
import app.unchuko.ui.LocalBottomInset

/** Scrolling settings sub-page: accent back link, Large Title, then [content] with 24dp between groups. */
@Composable
fun SettingsSubScreen(
    title: String,
    onBack: () -> Unit,
    backLabel: String = "Back",
    content: @Composable ColumnScope.() -> Unit) {
    val colors = UnchukoTheme.colors
    Column(
        Modifier
            .fillMaxSize()
            .background(colors.bg)
            .windowInsetsPadding(WindowInsets.statusBars)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        Column {
            Row(
                Modifier.padding(top = 8.dp).clickable(onClick = onBack),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(UIcons.Chevron, contentDescription = null, tint = colors.accent,
                    modifier = Modifier.size(20.dp).rotate(180f))
                Text(backLabel, style = UnchukoTheme.type.body, color = colors.accent)
            }
            LargeTitleHeader(title)
        }
        content()
        Spacer(Modifier.height(24.dp + LocalBottomInset.current))
    }
}
