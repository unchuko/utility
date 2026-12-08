package app.unchuko.design.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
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

/** What tapping a [UChip] does, which sets how TalkBack reads it. */
enum class UChipKind {
    /** One of a set (a filter): a radio button, read "selected" / "not selected". */
    Choice,

    /** An on/off setting (e.g. Wi-Fi only): a switch, read "on" / "off". */
    Toggle,

    /** A one-off action (e.g. Pause all): a plain button; `selected` only styles it. */
    Action,
}

@Composable
fun UChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    kind: UChipKind = UChipKind.Choice,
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
            .then(
                when (kind) {
                    UChipKind.Choice -> Modifier.selectable(selected, role = Role.RadioButton, onClick = onClick)
                    UChipKind.Toggle -> Modifier.toggleable(selected, role = Role.Switch, onValueChange = { onClick() })
                    UChipKind.Action -> Modifier.clickable(role = Role.Button, onClick = onClick)
                },
            )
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
