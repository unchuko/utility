package app.unchuko.data.settings

data class DownloadSettings(
    val wifiOnly: Boolean = true,
    val whileChargingOnly: Boolean = false,
    val advancedMode: Boolean = false,
    val defaultSubtitleLang: String? = null,
    val onboarded: Boolean = false,
    /** Spotlight tips finished or skipped (key `onboarding_tips_done`); "Show tips again" clears it. */
    val tipsDone: Boolean = false,
    /** Where a not-yet-onboarded user resumes: [STEP_WELCOME] or [STEP_APPEARANCE] (key `onboarding_step`). */
    val onboardingStep: String = STEP_WELCOME,
    /**
     * "Make it yours" was left with Continue or Skip (key `onboarding_appearance_offered`). False for users who
     * onboarded before the screen existed, so they get it once.
     */
    val appearanceOffered: Boolean = false,
) {
    companion object {
        const val STEP_WELCOME = "welcome"
        const val STEP_APPEARANCE = "appearance"
    }
}
