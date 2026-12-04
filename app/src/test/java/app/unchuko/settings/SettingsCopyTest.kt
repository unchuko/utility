package app.unchuko.settings

import android.Manifest
import app.unchuko.about.NETWORK_DESTINATIONS
import app.unchuko.about.formatFingerprint
import app.unchuko.about.sourceCodeUrl
import app.unchuko.engine.UpdateOutcome
import app.unchuko.onboarding.onboardingPermissions
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsCopyTest {
    @Test
    fun onboardingAsksNotificationsOn33AndStorageUpTo28() {
        assertArrayEquals(arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), onboardingPermissions(26))
        assertArrayEquals(arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), onboardingPermissions(28))
        assertArrayEquals(emptyArray<String>(), onboardingPermissions(29))
        assertArrayEquals(arrayOf(Manifest.permission.POST_NOTIFICATIONS), onboardingPermissions(33))
    }

    @Test
    fun ytDlpOutcomeCopy() {
        assertEquals("Up to date", updateOutcomeLabel(UpdateOutcome.UpToDate))
        assertEquals("Updated to 2026.11.20", updateOutcomeLabel(UpdateOutcome.Updated("2026.11.20")))
        assertEquals("Update failed: timeout", updateOutcomeLabel(UpdateOutcome.Failed("Update failed: timeout")))
        assertEquals("Update failed: SHA-256 verification failed",
            updateOutcomeLabel(UpdateOutcome.Failed("SHA-256 verification failed")))
        assertEquals("yt-dlp 2026.11.20 · Up to date", ytDlpCardLine("2026.11.20", UpdateOutcome.UpToDate))
        assertEquals("yt-dlp 2026.11.20", ytDlpCardLine("2026.11.20", null))
    }

    @Test
    fun aboutCopy() {
        assertEquals("0A:FF:00", formatFingerprint(byteArrayOf(0x0A, 0xFF.toByte(), 0x00)))
        assertEquals("https://github.com/someone/app", sourceCodeUrl("someone", "app"))
        assertTrue(NETWORK_DESTINATIONS[1].contains("release-assets.githubusercontent.com"))
        assertEquals("Nothing else — no analytics, ads or tracking.", NETWORK_DESTINATIONS.last())
    }
}
