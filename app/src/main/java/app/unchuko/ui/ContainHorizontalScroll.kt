package app.unchuko.ui

import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.Velocity

/**
 * Swallows the horizontal scroll / fling a horizontal scrollable leaves over at its edges, so it never chains
 * into the tab pager (content swipes and tab swipes never mix). Vertical deltas pass through untouched.
 * Apply as the outermost modifier of a LazyRow / horizontalScroll row.
 */
fun Modifier.containHorizontalScroll(): Modifier = nestedScroll(ConsumeHorizontalLeftover)

internal object ConsumeHorizontalLeftover : NestedScrollConnection {
    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset =
        Offset(available.x, 0f)

    override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity =
        Velocity(available.x, 0f)
}
