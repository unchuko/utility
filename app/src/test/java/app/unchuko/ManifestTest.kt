package app.unchuko

import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import app.unchuko.appearance.AppIcon
import app.unchuko.appearance.PackageManagerIconSwitcher
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.xmlpull.v1.XmlPullParser

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class ManifestTest {
    @Test
    fun backupDisabled() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val info = context.packageManager.getApplicationInfo(context.packageName, 0)
        assertEquals("allowBackup must be false", 0, info.flags and ApplicationInfo.FLAG_ALLOW_BACKUP)

        // Android 12+ ignores allowBackup for device-to-device transfer: the extraction rules must exclude everything.
        @Suppress("DiscouragedApi")
        val rulesId = context.resources.getIdentifier("data_extraction_rules", "xml", context.packageName)
        assertNotEquals("res/xml/data_extraction_rules.xml missing", 0, rulesId)
        val excluded = mutableMapOf<String, MutableSet<String>>()
        var section: String? = null
        context.resources.getXml(rulesId).use { p ->
            while (p.next() != XmlPullParser.END_DOCUMENT) {
                if (p.eventType != XmlPullParser.START_TAG) continue
                when (p.name) {
                    "cloud-backup", "device-transfer" -> section = p.name
                    "include" -> error("data_extraction_rules must not include anything")
                    "exclude" -> {
                        assertEquals(".", p.getAttributeValue(null, "path"))
                        excluded.getOrPut(section!!) { mutableSetOf() } += p.getAttributeValue(null, "domain")
                    }
                }
            }
        }
        val all = setOf("root", "file", "database", "sharedpref", "external")
        assertEquals(all, excluded["cloud-backup"].orEmpty().intersect(all))
        assertEquals(all, excluded["device-transfer"].orEmpty().intersect(all))
    }

    @Test
    fun launcherAliasesExactlyOneEnabled() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        fun launchers() = context.packageManager
            .queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(context.packageName), 0)
            .map { it.activityInfo.name }

        assertEquals(listOf(AppIcon.Default.alias), launchers())
        PackageManagerIconSwitcher(context).apply(AppIcon.Sunset)
        assertEquals(listOf(AppIcon.Sunset.alias), launchers())
        PackageManagerIconSwitcher(context).apply(AppIcon.Default)
        assertEquals(listOf(AppIcon.Default.alias), launchers())
    }
}
