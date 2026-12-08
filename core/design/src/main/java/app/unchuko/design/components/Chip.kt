package app.unchuko.design.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import app.unchuko.design.Radius
import app.unchuko.design.UnchukoTheme

@Composable
fun UChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    /** TalkBack state read after the label (e.g. "All downloads paused" on a Resume all chip). */
    stateDescription: String? = null,
) {
    val colors = UnchukoTheme.colors
    val (bg, fg) = if (selected) {
        colors.accent to colors.onAccent
    } else {
        colors.fill to colors.label
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(Radius.full))
            .background(bg)
            .clickable(role = Role.Button, onClick = onClick)
            .then(if (stateDescription != null) Modifier.semantics { this.stateDescription = stateDescription } else Modifier)
            .padding(horizontal = 14.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = UnchukoTheme.type.subheadEmphasized,
            color = fg
        )
    }
}
