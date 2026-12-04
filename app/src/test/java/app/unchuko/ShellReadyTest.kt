package app.unchuko

import app.unchuko.data.settings.ThemeSettings
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShellReadyTest {
    @Test
    fun notReadyUntilThemeAndOnboardedLoaded() {
        assertFalse(shellReady(theme = null, onboarded = null))
        assertFalse(shellReady(theme = ThemeSettings(), onboarded = null))
        assertFalse(shellReady(theme = null, onboarded = true))
        assertTrue(shellReady(theme = ThemeSettings(), onboarded = false))
        assertTrue(shellReady(theme = ThemeSettings(), onboarded = true))
    }
}
