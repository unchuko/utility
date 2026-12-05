package app.unchuko.design

import app.unchuko.design.components.TitleScroll
import app.unchuko.design.components.nextSmallTitleVisible
import app.unchuko.design.components.offerTitleScroll
import app.unchuko.design.components.snapTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CollapsingTitleLogicTest {
    private val h = 100f
    private val back = 8f

    @Test
    fun smallTitleHiddenWhileBigTitleFullyOrPartlyVisible() {
        assertFalse(nextSmallTitleVisible(false, hiddenPx = 0f, titleHeightPx = h, showBackPx = back))
        assertFalse(nextSmallTitleVisible(false, hiddenPx = 50f, titleHeightPx = h, showBackPx = back))
        assertFalse(nextSmallTitleVisible(false, hiddenPx = 99f, titleHeightPx = h, showBackPx = back))
    }

    @Test
    fun smallTitleShowsOnlyWhenBigTitleFullyHidden() {
        assertTrue(nextSmallTitleVisible(false, hiddenPx = 100f, titleHeightPx = h, showBackPx = back))
        assertTrue(nextSmallTitleVisible(false, hiddenPx = 99.7f, titleHeightPx = h, showBackPx = back))
    }

    @Test
    fun hysteresisKeepsSmallTitleUntilEightDpVisible() {
        assertTrue(nextSmallTitleVisible(true, hiddenPx = 99f, titleHeightPx = h, showBackPx = back))
        assertTrue(nextSmallTitleVisible(true, hiddenPx = 92.5f, titleHeightPx = h, showBackPx = back))
        assertFalse(nextSmallTitleVisible(true, hiddenPx = 92f, titleHeightPx = h, showBackPx = back))
        assertFalse(nextSmallTitleVisible(true, hiddenPx = 0f, titleHeightPx = h, showBackPx = back))
    }

    @Test
    fun hysteresisDoesNotReshowOnPartialHide() {
        // Hidden again after coming back to 8dp visible: stays off until fully hidden.
        assertFalse(nextSmallTitleVisible(false, hiddenPx = 95f, titleHeightPx = h, showBackPx = back))
    }

    @Test
    fun unmeasuredTitleNeverShowsSmallTitle() {
        assertFalse(nextSmallTitleVisible(false, hiddenPx = 0f, titleHeightPx = 0f, showBackPx = back))
        assertFalse(nextSmallTitleVisible(true, hiddenPx = 0f, titleHeightPx = 0f, showBackPx = back))
    }

    @Test
    fun snapGoesToNearestCleanState() {
        assertEquals(0f, snapTarget(hiddenPx = 30f, titleHeightPx = h))
        assertEquals(0f, snapTarget(hiddenPx = 50f, titleHeightPx = h))
        assertEquals(h, snapTarget(hiddenPx = 51f, titleHeightPx = h))
        assertEquals(h, snapTarget(hiddenPx = 99f, titleHeightPx = h))
    }

    @Test
    fun snapIsNullWhenAlreadyClean() {
        assertNull(snapTarget(hiddenPx = 0f, titleHeightPx = h))
        assertNull(snapTarget(hiddenPx = h, titleHeightPx = h))
        assertNull(snapTarget(hiddenPx = 0.2f, titleHeightPx = h))
        assertNull(snapTarget(hiddenPx = 10f, titleHeightPx = 0f))
    }

    @Test
    fun scrollingUpHidesTitleFirstAndConsumes() {
        assertEquals(TitleScroll(30f, -30f), offerTitleScroll(0f, h, -30f, canCollapse = true, isLeftover = false))
        // Only the rest of the title is consumed; the list gets the remainder.
        assertEquals(TitleScroll(100f, -20f), offerTitleScroll(80f, h, -50f, canCollapse = true, isLeftover = false))
        assertEquals(TitleScroll(100f, 0f), offerTitleScroll(100f, h, -10f, canCollapse = true, isLeftover = false))
    }

    @Test
    fun shortListKeepsTitle() {
        assertEquals(TitleScroll(0f, 0f), offerTitleScroll(0f, h, -30f, canCollapse = false, isLeftover = false))
    }

    @Test
    fun scrollingDownRevealsTitleOnlyWithLeftover() {
        assertEquals(TitleScroll(100f, 0f), offerTitleScroll(100f, h, 30f, canCollapse = true, isLeftover = false))
        assertEquals(TitleScroll(70f, 30f), offerTitleScroll(100f, h, 30f, canCollapse = false, isLeftover = true))
        assertEquals(TitleScroll(0f, 20f), offerTitleScroll(20f, h, 50f, canCollapse = false, isLeftover = true))
    }

    @Test
    fun unmeasuredTitleConsumesNothing() {
        assertEquals(TitleScroll(0f, 0f), offerTitleScroll(0f, 0f, -30f, canCollapse = true, isLeftover = false))
    }
}
