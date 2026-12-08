package app.unchuko.design.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.unchuko.design.Radius
import app.unchuko.design.UnchukoTheme
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch

/**
 * Content scope of [USheet] (laid out in a column). Not a layout scope on purpose, so [dismiss] stays callable from
 * inside nested Rows / Columns / groups.
 */
interface USheetScope {
    /**
     * Slides the sheet down, then calls the sheet's `onDismiss` and [then]. Only the first call counts, so a
     * double tap can't pick twice. [then] runs exactly once even when the slide is interrupted (a drag, or the
     * sheet leaving the screen mid-hide). Apply a pick before calling this when it must not wait for the slide;
     * pass leave-the-screen work (navigate, finish) as [then].
     */
    fun dismiss(then: () -> Unit = {})
}

/** Once-only bookkeeping behind [USheetScope.dismiss] and the sheet's own swipe / scrim / back dismissal. */
internal class SheetDismissal(private val onDismiss: () -> Unit) {
    private var started = false
    private var closed = false

    /** True the first time; later dismiss calls are ignored. */
    fun begin(): Boolean {
        if (started) return false
        started = true
        return true
    }

    /** Calls `onDismiss` at most once however many paths reach it, then [then]. */
    fun close(then: () -> Unit = {}) {
        if (!closed) {
            closed = true
            onDismiss()
        }
        then()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun USheet(
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    scrimColor: Color = BottomSheetDefaults.ScrimColor,
    skipPartiallyExpanded: Boolean = false,
    content: @Composable USheetScope.() -> Unit
) {
    val colors = UnchukoTheme.colors
    val reduced = UnchukoTheme.reducedMotion
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = skipPartiallyExpanded)
    val currentOnDismiss by rememberUpdatedState(onDismiss)
    val dismissal = remember { SheetDismissal { currentOnDismiss() } }
    val scope = rememberCoroutineScope()

    ModalBottomSheet(
        onDismissRequest = { dismissal.close() },
        sheetState = sheetState,
        scrimColor = scrimColor,
        containerColor = colors.bg,
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(top = 8.dp)
                    .size(width = 36.dp, height = 5.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(colors.label3)
            )
        },
        shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
        modifier = modifier
    ) {
        Column {
            val sheetScope = remember(reduced) {
                object : USheetScope {
                    override fun dismiss(then: () -> Unit) {
                        if (!dismissal.begin()) return
                        if (reduced) {
                            dismissal.close(then)
                            return
                        }
                        // UNDISPATCHED: the try is entered now, so a cancel before the first frame still closes.
                        scope.launch(start = CoroutineStart.UNDISPATCHED) {
                            try {
                                sheetState.hide()
                            } finally {
                                dismissal.close(then)
                            }
                        }
                    }
                }
            }
            sheetScope.content()
        }
    }
}
