package app.unchuko.design.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import app.unchuko.design.Radius
import app.unchuko.design.UIcons
import app.unchuko.design.UnchukoTheme

@Composable
fun USearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String = "Paste a link or search your library",
    onPasteClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = UnchukoTheme.colors

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Radius.md))
            .background(colors.fill)
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = UIcons.Link,
            contentDescription = null,
            tint = colors.label2,
            modifier = Modifier.size(18.dp)
        )

        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            textStyle = UnchukoTheme.type.body.copy(color = colors.label),
            modifier = Modifier.weight(1f),
            decorationBox = { innerTextField ->
                if (value.isEmpty()) {
                    Text(
                        text = placeholder,
                        style = UnchukoTheme.type.body,
                        color = colors.label2
                    )
                }
                innerTextField()
            }
        )

        Icon(
            imageVector = UIcons.Clipboard,
            contentDescription = "Paste",
            tint = colors.accent,
            modifier = Modifier
                .size(20.dp)
                .clickable(onClick = onPasteClick)
        )
    }
}
