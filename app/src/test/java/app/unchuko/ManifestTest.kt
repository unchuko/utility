package app.unchuko

import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import app.unchuko.appearance.AppIcon
import app.unchuko.appearance.PackageManagerIconSwitcher
import app.unchuko.appearance.enabledLauncherIcon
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

        assertEquals(listOf(AppIcon.Light.alias), launchers())
        assertEquals(AppIcon.Light, enabledLauncherIcon(context)) // manifest default
        PackageManagerIconSwitcher(context).apply(AppIcon.Sunset)
        assertEquals(listOf(AppIcon.Sunset.alias), launchers())
        assertEquals(AppIcon.Sunset, enabledLauncherIcon(context))
        PackageManagerIconSwitcher(context).apply(AppIcon.Light)
        assertEquals(listOf(AppIcon.Light.alias), launchers())
    }

    /** Every launcher alias that ever shipped must stay in the manifest: its enabled state is stored per name. */
    @Test
    fun everShippedLauncherAliasesStillExist() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val shipped = listOf("LauncherDefault", "LauncherMono", "LauncherLight", "LauncherSunset")
        shipped.forEach { name ->
            context.packageManager.getActivityInfo(android.content.ComponentName(context.packageName, "app.unchuko.$name"), PackageManager.MATCH_DISABLED_COMPONENTS)
        }
    }

    /** An install that had picked the old Light alias (Default switched off) still has a launcher entry. */
    @Test
    fun legacyLightPickStillLaunches() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val pm = context.packageManager
        fun set(alias: String, state: Int) =
            pm.setComponentEnabledSetting(android.content.ComponentName(context.packageName, alias), state, PackageManager.DONT_KILL_APP)
        set("app.unchuko.LauncherLight", PackageManager.COMPONENT_ENABLED_STATE_ENABLED)
        set("app.unchuko.LauncherDefault", PackageManager.COMPONENT_ENABLED_STATE_DISABLED)
        fun launchers() = pm
            .queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(context.packageName), 0)
            .map { it.activityInfo.name }
        assertEquals(listOf("app.unchuko.LauncherLight"), launchers())
        assertEquals(AppIcon.Light, enabledLauncherIcon(context)) // the legacy alias counts as Light
        // Two launcher entries (a switch cut short) is unknown, so the applier switches to repair it.
        set("app.unchuko.LauncherMono", PackageManager.COMPONENT_ENABLED_STATE_ENABLED)
        assertEquals(null, enabledLauncherIcon(context))
        set("app.unchuko.LauncherMono", PackageManager.COMPONENT_ENABLED_STATE_DISABLED)
        // No launcher entry at all is unknown too.
        (AppIcon.entries.map { it.alias } + "app.unchuko.LauncherLight")
            .forEach { set(it, PackageManager.COMPONENT_ENABLED_STATE_DISABLED) }
        assertEquals(null, enabledLauncherIcon(context))
        set("app.unchuko.LauncherLight", PackageManager.COMPONENT_ENABLED_STATE_ENABLED)

        // Picking any icon switches the legacy alias off, leaving exactly the chosen one.
        PackageManagerIconSwitcher(context).apply(AppIcon.Mono)
        assertEquals(listOf(AppIcon.Mono.alias), launchers())
        PackageManagerIconSwitcher(context).apply(AppIcon.Light)
        assertEquals(listOf(AppIcon.Light.alias), launchers())
    }
}
