package app.unchuko.appearance

import app.unchuko.R
import org.junit.Assert.assertEquals
import org.junit.Test

class SplashThemeTest {
    @Test
    fun everyIconHasItsOwnSplashTheme() {
        assertEquals(AppIcon.entries.size, AppIcon.entries.map { it.splashTheme }.toSet().size)
    }

    @Test
    fun lightIconUsesTheManifestStartingTheme() {
        assertEquals(R.style.Theme_Unchuko_Starting, AppIcon.Light.splashTheme)
    }

    @Test
    fun monoUsesTheMonoSplashTheme() {
        assertEquals(R.style.Theme_Unchuko_Starting_Mono, AppIcon.Mono.splashTheme)
    }
}
