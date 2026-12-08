package app.unchuko.design.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.unchuko.design.UIcons
import app.unchuko.design.UnchukoTheme

enum class Tab { Home, Library, Downloads, Settings }

@Composable
fun UTabBar(
    selected: Tab,
    onSelect: (Tab) -> Unit,
    modifier: Modifier = Modifier,
    /** Extra modifier per tab item (e.g. a spotlight target). */
    itemModifier: (Tab) -> Modifier = { Modifier },
) {
    val colors = UnchukoTheme.colors
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val bottomPadding = if (navBarBottom > 0.dp) navBarBottom + 8.dp else 30.dp

    Row(
        modifier = modifier
            .fillMaxWidth()
            .glass(color = colors.glass, alpha = 0.82f, hairlineTop = true)
            .padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = bottomPadding),
        horizontalArrangement = Arrangement.SpaceEvenly
    ) {
        TabItem(
            icon = UIcons.Home,
            label = "Home",
            isSelected = selected == Tab.Home,
            onClick = { onSelect(Tab.Home) },
            modifier = itemModifier(Tab.Home)
        )
        TabItem(
            icon = UIcons.Library,
            label = "Library",
            isSelected = selected == Tab.Library,
            onClick = { onSelect(Tab.Library) },
            modifier = itemModifier(Tab.Library)
        )
        TabItem(
            icon = UIcons.Download,
            label = "Downloads",
            isSelected = selected == Tab.Downloads,
            onClick = { onSelect(Tab.Downloads) },
            modifier = itemModifier(Tab.Downloads)
        )
        TabItem(
            icon = UIcons.Settings,
            label = "Settings",
            isSelected = selected == Tab.Settings,
            onClick = { onSelect(Tab.Settings) },
            modifier = itemModifier(Tab.Settings)
        )
    }
}

@Composable
private fun TabItem(
    icon: ImageVector,
    label: String,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = UnchukoTheme.colors
    val tint = if (isSelected) colors.accent else colors.label2

    Column(
        modifier = modifier
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .semantics {
                role = Role.Tab
                selected = isSelected
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(24.dp)
        )
        Text(
            text = label,
            style = UnchukoTheme.type.caption2,
            color = tint
        )
    }
}
