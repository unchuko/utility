package app.unchuko

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShareActivityCloseTest {
    @Test
    fun sheetCloseFinishesOnlyARealLeave() {
        assertTrue(finishesOnSheetClose(isFinishing = false, isChangingConfigurations = false))
        assertFalse(finishesOnSheetClose(isFinishing = true, isChangingConfigurations = false)) // once only
        // Rotation mid-slide: the sheet's scope is cancelled and closes, but the activity is being recreated.
        assertFalse(finishesOnSheetClose(isFinishing = false, isChangingConfigurations = true))
    }
}
