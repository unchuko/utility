package app.unchuko.downloads

import android.os.Environment
import android.os.StatFs
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.unchuko.design.UnchukoTheme
import app.unchuko.design.components.UGroup
import app.unchuko.ui.displaySize

/** Device storage numbers for the STORAGE card; [otherBytes] = used − videos − music, clamped ≥ 0. */
data class StorageStats(
    val usedBytes: Long,
    val totalBytes: Long,
    val videoBytes: Long,
    val musicBytes: Long,
) {
    val otherBytes: Long get() = (usedBytes - videoBytes - musicBytes).coerceAtLeast(0)
}

data class DeviceStorage(val usedBytes: Long, val totalBytes: Long)

/** Used/total of the shared external storage volume (where the library lives). */
fun externalDeviceStorage(): DeviceStorage {
    val fs = StatFs(Environment.getExternalStorageDirectory().path)
    return DeviceStorage(usedBytes = fs.totalBytes - fs.availableBytes, totalBytes = fs.totalBytes)
}

private val MusicColor = Color(0xFFFF2D55)
private val OtherColor = Color(0xFFAEAEB2)

/** STORAGE group: "21.6 GB used" / "of 64 GB", an 8dp segmented bar and a legend. */
@Composable
fun StorageOverview(stats: StorageStats, modifier: Modifier = Modifier) {
    val colors = UnchukoTheme.colors
    UGroup(label = "STORAGE", modifier = modifier) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("${displaySize(stats.usedBytes)} used", style = UnchukoTheme.type.headline, color = colors.label)
                Text("of ${displaySize(stats.totalBytes)}", style = UnchukoTheme.type.subhead, color = colors.label2)
            }

            val total = stats.totalBytes.coerceAtLeast(1).toFloat()
            val segments = listOf(
                stats.videoBytes to colors.accent,
                stats.musicBytes to MusicColor,
                stats.otherBytes to OtherColor,
            )
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(colors.fill),
            ) {
                segments.forEach { (bytes, color) ->
                    val fraction = (bytes / total).coerceIn(0f, 1f)
                    if (fraction > 0f) {
                        Box(Modifier.weight(fraction).height(8.dp).background(color))
                    }
                }
                val free = (1f - segments.sumOf { it.first }.toFloat() / total).coerceIn(0f, 1f)
                if (free > 0f) Box(Modifier.weight(free).height(8.dp))
            }

            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Legend(colors.accent, "Videos ${displaySize(stats.videoBytes)}")
                Legend(MusicColor, "Music ${displaySize(stats.musicBytes)}")
                Legend(OtherColor, "Other")
            }
        }
    }
}

@Composable
private fun Legend(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(color))
        Text(label, style = UnchukoTheme.type.footnote, color = UnchukoTheme.colors.label2)
    }
}
