package app.unchuko.data.settings

data class DownloadSettings(
    val wifiOnly: Boolean = true,
    val whileChargingOnly: Boolean = false,
    val advancedMode: Boolean = false,
    val defaultSubtitleLang: String? = null,
    val onboarded: Boolean = false
)
