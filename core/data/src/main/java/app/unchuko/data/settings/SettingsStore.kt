package app.unchuko.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import app.unchuko.design.Accent
import app.unchuko.design.AccentPreset
import app.unchuko.design.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

class SettingsStore internal constructor(
    private val dataStore: DataStore<Preferences>
) {
    constructor(context: Context) : this(context.dataStore)
    // Theme keys
    private val KEY_THEME_MODE = stringPreferencesKey("theme_mode")
    private val KEY_THEME_ACCENT = stringPreferencesKey("theme_accent")
    private val KEY_THEME_TINT_ARTWORK = booleanPreferencesKey("theme_tint_artwork")
    private val KEY_THEME_HIGH_CONTRAST = booleanPreferencesKey("theme_high_contrast")
    private val KEY_THEME_APP_ICON = stringPreferencesKey("theme_app_icon")

    // Download keys
    private val KEY_DOWNLOAD_WIFI_ONLY = booleanPreferencesKey("download_wifi_only")
    private val KEY_DOWNLOAD_CHARGING_ONLY = booleanPreferencesKey("download_charging_only")
    private val KEY_DOWNLOAD_ADVANCED = booleanPreferencesKey("download_advanced")
    private val KEY_DOWNLOAD_SUBTITLE_LANG = stringPreferencesKey("download_subtitle_lang")
    private val KEY_DOWNLOAD_ONBOARDED = booleanPreferencesKey("download_onboarded")
    private val KEY_ONBOARDING_TIPS_DONE = booleanPreferencesKey("onboarding_tips_done")
    private val KEY_ONBOARDING_STEP = stringPreferencesKey("onboarding_step")
    private val KEY_ONBOARDING_APPEARANCE_OFFERED = booleanPreferencesKey("onboarding_appearance_offered")
    /**
     * One-time reset of While charging: 1.1.0 force-disabled it, so an old stored `true` must not silently come
     * back. Until this flag is written, the stored value reads as off; the first downloads-settings write sets
     * the flag and stores the (then off, unless the user just turned it on) value, so users opt in again.
     */
    private val KEY_DOWNLOAD_CHARGING_RESET_DONE = booleanPreferencesKey("download_charging_reset_done")

    // Lock keys
    private val KEY_LOCK_ENABLED = booleanPreferencesKey("lock_enabled")
    private val KEY_LOCK_PIN_HASH = stringPreferencesKey("lock_pin_hash")
    private val KEY_LOCK_USE_BIOMETRIC = booleanPreferencesKey("lock_use_biometric")
    private val KEY_LOCK_AUTO_LOCK_SEC = intPreferencesKey("lock_auto_lock_sec")
    private val KEY_LOCK_STATE_FAILURES = intPreferencesKey("lock_state_failures")
    private val KEY_LOCK_STATE_LOCKED_UNTIL_MS = longPreferencesKey("lock_state_locked_until_ms")
    private val KEY_LOCK_STATE_ELAPSED_UNTIL_MS = longPreferencesKey("lock_state_elapsed_until_ms")
    private val KEY_LOCK_PIN_LENGTH = intPreferencesKey("lock_pin_length")

    // Library keys
    private val KEY_LIBRARY_VIEW_VIDEOS = stringPreferencesKey("library_view_videos")
    private val KEY_LIBRARY_VIEW_MUSIC = stringPreferencesKey("library_view_music")

    /** Grid or list per Library segment; unset segments use the [LibraryViewModes] defaults. */
    val libraryViewModes: Flow<LibraryViewModes> = dataStore.data.map(::readLibraryViewModes)

    suspend fun updateLibraryViewModes(transform: (LibraryViewModes) -> LibraryViewModes) {
        dataStore.edit { prefs ->
            val updated = transform(readLibraryViewModes(prefs))
            prefs[KEY_LIBRARY_VIEW_VIDEOS] = updated.videos.name
            prefs[KEY_LIBRARY_VIEW_MUSIC] = updated.music.name
        }
    }

    private fun readLibraryViewModes(prefs: Preferences): LibraryViewModes {
        val defaults = LibraryViewModes()
        return LibraryViewModes(
            videos = LibraryViewMode.parse(prefs[KEY_LIBRARY_VIEW_VIDEOS], defaults.videos),
            music = LibraryViewMode.parse(prefs[KEY_LIBRARY_VIEW_MUSIC], defaults.music),
        )
    }

    val theme: Flow<ThemeSettings> = dataStore.data.map { prefs ->
        ThemeSettings(
            mode = prefs[KEY_THEME_MODE]?.let { ThemeMode.valueOf(it) } ?: ThemeMode.System,
            accent = parseAccent(prefs[KEY_THEME_ACCENT]),
            tintFromArtwork = prefs[KEY_THEME_TINT_ARTWORK] ?: true,
            highContrast = prefs[KEY_THEME_HIGH_CONTRAST] ?: false,
            appIcon = prefs[KEY_THEME_APP_ICON] ?: "light"
        )
    }

    val downloads: Flow<DownloadSettings> = dataStore.data.map { prefs ->
        DownloadSettings(
            wifiOnly = prefs[KEY_DOWNLOAD_WIFI_ONLY] ?: true,
            whileChargingOnly = readWhileCharging(prefs),
            advancedMode = prefs[KEY_DOWNLOAD_ADVANCED] ?: false,
            defaultSubtitleLang = prefs[KEY_DOWNLOAD_SUBTITLE_LANG],
            onboarded = prefs[KEY_DOWNLOAD_ONBOARDED] ?: false,
            tipsDone = prefs[KEY_ONBOARDING_TIPS_DONE] ?: false,
            onboardingStep = prefs[KEY_ONBOARDING_STEP] ?: DownloadSettings.STEP_WELCOME,
            appearanceOffered = prefs[KEY_ONBOARDING_APPEARANCE_OFFERED] ?: false,
        )
    }

    val lock: Flow<LockSettings> = dataStore.data.map { prefs ->
        LockSettings(
            enabled = prefs[KEY_LOCK_ENABLED] ?: false,
            pinHash = prefs[KEY_LOCK_PIN_HASH],
            useBiometric = prefs[KEY_LOCK_USE_BIOMETRIC] ?: true,
            autoLockAfterSec = prefs[KEY_LOCK_AUTO_LOCK_SEC] ?: 60,
            state = LockState(
                failures = prefs[KEY_LOCK_STATE_FAILURES] ?: 0,
                lockedUntilMs = prefs[KEY_LOCK_STATE_LOCKED_UNTIL_MS] ?: 0,
                elapsedUntilMs = prefs[KEY_LOCK_STATE_ELAPSED_UNTIL_MS] ?: 0
            ),
            pinLength = prefs[KEY_LOCK_PIN_LENGTH] ?: 0
        )
    }

    suspend fun updateTheme(transform: (ThemeSettings) -> ThemeSettings) {
        dataStore.edit { prefs ->
            val current = ThemeSettings(
                mode = prefs[KEY_THEME_MODE]?.let { ThemeMode.valueOf(it) } ?: ThemeMode.System,
                accent = parseAccent(prefs[KEY_THEME_ACCENT]),
                tintFromArtwork = prefs[KEY_THEME_TINT_ARTWORK] ?: true,
                highContrast = prefs[KEY_THEME_HIGH_CONTRAST] ?: false,
                appIcon = prefs[KEY_THEME_APP_ICON] ?: "light"
            )
            val updated = transform(current)
            prefs[KEY_THEME_MODE] = updated.mode.name
            prefs[KEY_THEME_ACCENT] = formatAccent(updated.accent)
            prefs[KEY_THEME_TINT_ARTWORK] = updated.tintFromArtwork
            prefs[KEY_THEME_HIGH_CONTRAST] = updated.highContrast
            prefs[KEY_THEME_APP_ICON] = updated.appIcon
        }
    }

    private fun readWhileCharging(prefs: Preferences): Boolean =
        prefs[KEY_DOWNLOAD_CHARGING_RESET_DONE] == true && prefs[KEY_DOWNLOAD_CHARGING_ONLY] == true

    suspend fun updateDownloads(transform: (DownloadSettings) -> DownloadSettings) {
        dataStore.edit { prefs ->
            val current = DownloadSettings(
                wifiOnly = prefs[KEY_DOWNLOAD_WIFI_ONLY] ?: true,
                whileChargingOnly = readWhileCharging(prefs),
                advancedMode = prefs[KEY_DOWNLOAD_ADVANCED] ?: false,
                defaultSubtitleLang = prefs[KEY_DOWNLOAD_SUBTITLE_LANG],
                onboarded = prefs[KEY_DOWNLOAD_ONBOARDED] ?: false,
                tipsDone = prefs[KEY_ONBOARDING_TIPS_DONE] ?: false,
                onboardingStep = prefs[KEY_ONBOARDING_STEP] ?: DownloadSettings.STEP_WELCOME,
                appearanceOffered = prefs[KEY_ONBOARDING_APPEARANCE_OFFERED] ?: false,
            )
            val updated = transform(current)
            prefs[KEY_DOWNLOAD_WIFI_ONLY] = updated.wifiOnly
            prefs[KEY_DOWNLOAD_CHARGING_ONLY] = updated.whileChargingOnly
            prefs[KEY_DOWNLOAD_CHARGING_RESET_DONE] = true
            prefs[KEY_DOWNLOAD_ADVANCED] = updated.advancedMode
            if (updated.defaultSubtitleLang != null) {
                prefs[KEY_DOWNLOAD_SUBTITLE_LANG] = updated.defaultSubtitleLang
            } else {
                prefs.remove(KEY_DOWNLOAD_SUBTITLE_LANG)
            }
            prefs[KEY_DOWNLOAD_ONBOARDED] = updated.onboarded
            prefs[KEY_ONBOARDING_TIPS_DONE] = updated.tipsDone
            prefs[KEY_ONBOARDING_STEP] = updated.onboardingStep
            prefs[KEY_ONBOARDING_APPEARANCE_OFFERED] = updated.appearanceOffered
        }
    }

    suspend fun updateLock(transform: (LockSettings) -> LockSettings) {
        dataStore.edit { prefs ->
            val current = LockSettings(
                enabled = prefs[KEY_LOCK_ENABLED] ?: false,
                pinHash = prefs[KEY_LOCK_PIN_HASH],
                useBiometric = prefs[KEY_LOCK_USE_BIOMETRIC] ?: true,
                autoLockAfterSec = prefs[KEY_LOCK_AUTO_LOCK_SEC] ?: 60,
                state = LockState(
                    failures = prefs[KEY_LOCK_STATE_FAILURES] ?: 0,
                    lockedUntilMs = prefs[KEY_LOCK_STATE_LOCKED_UNTIL_MS] ?: 0,
                elapsedUntilMs = prefs[KEY_LOCK_STATE_ELAPSED_UNTIL_MS] ?: 0
                ),
                pinLength = prefs[KEY_LOCK_PIN_LENGTH] ?: 0
            )
            val updated = transform(current)
            prefs[KEY_LOCK_ENABLED] = updated.enabled
            if (updated.pinHash != null) {
                prefs[KEY_LOCK_PIN_HASH] = updated.pinHash
            } else {
                prefs.remove(KEY_LOCK_PIN_HASH)
            }
            prefs[KEY_LOCK_USE_BIOMETRIC] = updated.useBiometric
            prefs[KEY_LOCK_AUTO_LOCK_SEC] = updated.autoLockAfterSec
            prefs[KEY_LOCK_STATE_FAILURES] = updated.state.failures
            prefs[KEY_LOCK_STATE_LOCKED_UNTIL_MS] = updated.state.lockedUntilMs
            prefs[KEY_LOCK_STATE_ELAPSED_UNTIL_MS] = updated.state.elapsedUntilMs
            prefs[KEY_LOCK_PIN_LENGTH] = updated.pinLength
        }
    }

    private fun parseAccent(value: String?): Accent {
        if (value == null) return Accent.Preset(AccentPreset.Iris)
        return when {
            value.startsWith("preset:") -> {
                val presetName = value.substringAfter("preset:")
                Accent.Preset(AccentPreset.valueOf(presetName))
            }
            value.startsWith("custom:") -> {
                val hex = value.substringAfter("custom:")
                Accent.Custom(hex.toLong(16))
            }
            else -> Accent.Preset(AccentPreset.Iris)
        }
    }

    private fun formatAccent(accent: Accent): String {
        return when (accent) {
            is Accent.Preset -> "preset:${accent.p.name}"
            is Accent.Custom -> "custom:${accent.argb.toString(16).uppercase()}"
        }
    }
}
