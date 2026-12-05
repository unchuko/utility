package app.unchuko.design.components

// Pure decisions for [CollapsingLargeTitleScaffold]. All values are pixels; "hidden" is how much of the
// big title has scrolled out of view (0 = fully shown, titleHeight = fully hidden).

/** Sub-pixel slack: a title within this of fully hidden counts as fully hidden. */
internal const val HIDDEN_EPSILON_PX = 0.5f

/**
 * Whether the small bar title shows, with hysteresis: it turns on only once the big title is fully hidden,
 * and turns off only once at least [showBackPx] of the big title is visible again. A title not measured
 * yet ([titleHeightPx] ≤ 0) never shows the small title.
 */
fun nextSmallTitleVisible(visible: Boolean, hiddenPx: Float, titleHeightPx: Float, showBackPx: Float): Boolean {
    if (titleHeightPx <= 0f) return false
    val shownPx = titleHeightPx - hiddenPx
    return if (visible) shownPx < showBackPx else shownPx <= HIDDEN_EPSILON_PX
}

/**
 * Where a partly hidden big title should settle once scrolling stops: the nearer clean state (0 = shown,
 * [titleHeightPx] = hidden; a tie shows it). Null when it is already clean, so nothing animates.
 */
fun snapTarget(hiddenPx: Float, titleHeightPx: Float): Float? {
    if (titleHeightPx <= 0f) return null
    if (hiddenPx <= HIDDEN_EPSILON_PX || hiddenPx >= titleHeightPx - HIDDEN_EPSILON_PX) return null
    return if (hiddenPx > titleHeightPx / 2f) titleHeightPx else 0f
}

/** Result of offering a scroll delta to the big title: its new hidden amount and the delta it used. */
data class TitleScroll(val hiddenPx: Float, val consumedPx: Float)

/**
 * Offers a vertical scroll [deltaY] (negative = content moving up) to the big title before or after the list
 * uses it. Moving up hides the title first, but only when the list itself could scroll ([canCollapse]), so a
 * short list keeps its title. Moving down reveals the title only with what the list left over (it is at its
 * top), which [isLeftover] marks. Returns the new hidden amount and how much of [deltaY] it consumed.
 */
fun offerTitleScroll(
    hiddenPx: Float,
    titleHeightPx: Float,
    deltaY: Float,
    canCollapse: Boolean,
    isLeftover: Boolean,
): TitleScroll {
    if (titleHeightPx <= 0f || deltaY == 0f) return TitleScroll(hiddenPx, 0f)
    if (deltaY < 0f && !canCollapse) return TitleScroll(hiddenPx, 0f)
    if (deltaY > 0f && !isLeftover) return TitleScroll(hiddenPx, 0f)
    val next = (hiddenPx - deltaY).coerceIn(0f, titleHeightPx)
    return TitleScroll(next, hiddenPx - next)
}

/**
 * Whether scrolling up may hide (more of) the title: when the list can scroll, or once hiding has begun. The
 * second case matters when content overflows by less than the title: hiding the title makes the list area
 * taller, so the list stops being scrollable part way, and the title must still finish hiding.
 */
fun canCollapseTitle(hiddenPx: Float, listCanScrollForward: Boolean): Boolean =
    listCanScrollForward || hiddenPx > HIDDEN_EPSILON_PX

/**
 * Whether content ending at [contentEndPx] (null = unknown) would fit in the list area with the title fully
 * shown, given that [hiddenPx] of title currently gives the list extra height ending at [viewportEndPx]. Only
 * then may a hidden title come back by itself; content that needs the extra room keeps the title hidden.
 */
fun contentFitsWithTitleShown(contentEndPx: Float?, viewportEndPx: Float, hiddenPx: Float): Boolean =
    contentEndPx != null && contentEndPx <= viewportEndPx - hiddenPx + HIDDEN_EPSILON_PX

/** Width the centered small title may use: clear of the trailing control (plus [gapPx]) on both sides. */
fun smallTitleMaxWidth(barWidthPx: Int, trailingWidthPx: Int, gapPx: Int): Int {
    val reserve = if (trailingWidthPx > 0) trailingWidthPx + gapPx else 0
    return (barWidthPx - 2 * reserve).coerceAtLeast(0)
}
