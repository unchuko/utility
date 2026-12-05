package app.unchuko.design

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import app.unchuko.design.components.*

@Preview(name = "Light", showBackground = true)
@Composable
private fun ComponentsPreviewLight() {
    UnchukoTheme(mode = ThemeMode.Light) {
        Column(
            modifier = Modifier
                .background(UnchukoTheme.colors.bg)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            UButton(text = "Primary Button", onClick = {})
            UButton(text = "Tinted Button", onClick = {}, style = UButtonStyle.Tinted)
            UButton(text = "Plain Button", onClick = {}, style = UButtonStyle.Plain)

            UChip(label = "Selected Chip", selected = true, onClick = {})
            UChip(label = "Unselected Chip", selected = false, onClick = {})

            UToggle(checked = true, onCheckedChange = {})
            UToggle(checked = false, onCheckedChange = {})

            UFormatRow(
                title = "1080p",
                detail = "MP4",
                size = "125 MB",
                selected = true,
                onToggle = {}
            )

            UListRow(
                title = "Accent Color",
                value = "Iris",
                icon = UIcons.Palette,
                onClick = {}
            )

            USearchField(
                value = "",
                onValueChange = {},
                trailing = USearchTrailing.Paste {}
            )

            USegmented(
                options = listOf("Audio", "Video"),
                selectedIndex = 0,
                onSelect = {}
            )

            UVideoCard(
                title = "Sample Video Title",
                meta = "YouTube • 2 days ago",
                duration = "12:34",
                source = "YouTube",
                thumbnail = null,
                onClick = {}
            )

            UDownloadItem(
                title = "Sample Download",
                status = "Downloading... 45%",
                state = ItemState.Downloading,
                progress = 0.45f,
                thumbnail = null,
                onAction = {}
            )

            UMiniPlayer(
                title = "Playing Now",
                subtitle = "Artist Name",
                artwork = null,
                isPlaying = true,
                onPlayPause = {},
                onNext = {},
                onClick = {}
            )

            UClipboardBanner(
                title = "Link copied",
                subtitle = "Tap Get to download",
                onGet = {},
                onDismiss = {}
            )

            UTabBar(
                selected = Tab.Home,
                onSelect = {}
            )
        }
    }
}

@Preview(name = "Dark", showBackground = true)
@Composable
private fun ComponentsPreviewDark() {
    UnchukoTheme(mode = ThemeMode.Dark) {
        Column(
            modifier = Modifier
                .background(UnchukoTheme.colors.bg)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            UButton(text = "Primary Button", onClick = {})
            UChip(label = "Selected Chip", selected = true, onClick = {})
            UToggle(checked = true, onCheckedChange = {})

            UFormatRow(
                title = "1080p",
                detail = "MP4",
                size = "125 MB",
                selected = true,
                onToggle = {}
            )

            UListRow(
                title = "Accent Color",
                value = "Iris",
                icon = UIcons.Palette,
                onClick = {}
            )

            UVideoCard(
                title = "Sample Video Title",
                meta = "YouTube • 2 days ago",
                duration = "12:34",
                source = "YouTube",
                thumbnail = null,
                onClick = {}
            )

            UMiniPlayer(
                title = "Playing Now",
                subtitle = "Artist Name",
                artwork = null,
                isPlaying = true,
                onPlayPause = {},
                onNext = {},
                onClick = {}
            )
        }
    }
}

@Preview(name = "Pure Black", showBackground = true)
@Composable
private fun ComponentsPreviewPureBlack() {
    UnchukoTheme(mode = ThemeMode.PureBlack) {
        Column(
            modifier = Modifier
                .background(UnchukoTheme.colors.bg)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            UButton(text = "Primary Button", onClick = {})
            UChip(label = "Selected Chip", selected = true, onClick = {})
            UToggle(checked = true, onCheckedChange = {})

            UFormatRow(
                title = "1080p",
                detail = "MP4",
                size = "125 MB",
                selected = true,
                onToggle = {}
            )

            UListRow(
                title = "Accent Color",
                value = "Iris",
                icon = UIcons.Palette,
                onClick = {}
            )

            UVideoCard(
                title = "Sample Video Title",
                meta = "YouTube • 2 days ago",
                duration = "12:34",
                source = "YouTube",
                thumbnail = null,
                onClick = {}
            )

            UMiniPlayer(
                title = "Playing Now",
                subtitle = "Artist Name",
                artwork = null,
                isPlaying = true,
                onPlayPause = {},
                onNext = {},
                onClick = {}
            )
        }
    }
}
