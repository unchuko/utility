package app.unchuko.nav

import androidx.compose.foundation.pager.PagerState
import app.unchuko.design.motion.UMotion
import kotlin.math.abs

// Tab taps across the pager (transition audit F6): a tap more than one page away jumps to the target's
// neighbour at once, then animates only the last page, so the intermediate tabs never fly past.

/** Duration of the one animated page of a tab tap. */
const val TAB_PAGE_MILLIS = UMotion.MediumMillis

/** The page to jump to instantly before animating from [current] to [target], or null if one page or less apart. */
fun tabJumpStart(current: Int, target: Int): Int? = when {
    abs(target - current) <= 1 -> null
    target > current -> target - 1
    else -> target + 1
}

/** Shows [page]: neighbour jump ([tabJumpStart]) then a [TAB_PAGE_MILLIS] animation; at once when [reduced]. */
suspend fun PagerState.showTabPage(page: Int, reduced: Boolean) {
    if (reduced) {
        scrollToPage(page)
        return
    }
    tabJumpStart(currentPage, page)?.let { scrollToPage(it) }
    animateScrollToPage(page, animationSpec = UMotion.standardTween(TAB_PAGE_MILLIS))
}
