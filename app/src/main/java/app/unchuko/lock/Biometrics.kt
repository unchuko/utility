package app.unchuko.lock

import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity

/** Whether a class-3 (strong) biometric is enrolled and usable. Gates the "Use fingerprint" toggle and button. */
fun strongBiometricAvailable(context: Context): Boolean =
    BiometricManager.from(context).canAuthenticate(BIOMETRIC_STRONG) == BiometricManager.BIOMETRIC_SUCCESS

tailrec fun Context.findFragmentActivity(): FragmentActivity? = when (this) {
    is FragmentActivity -> this
    is ContextWrapper -> baseContext.findFragmentActivity()
    else -> null
}

/**
 * Shows BiometricPrompt with BIOMETRIC_STRONG, plus the device PIN/pattern as a fallback on API 30+
 * (BIOMETRIC_STRONG | DEVICE_CREDENTIAL is only supported from API 30). Below 30 the negative button returns
 * to the app's own keypad. [onSuccess] runs on the main thread; errors/cancel are silent (keypad stays).
 */
fun promptBiometric(activity: FragmentActivity, title: String, onSuccess: () -> Unit) {
    val prompt = BiometricPrompt(
        activity,
        ContextCompat.getMainExecutor(activity),
        object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onSuccess()
        },
    )
    val info = BiometricPrompt.PromptInfo.Builder().setTitle(title).apply {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            setAllowedAuthenticators(BIOMETRIC_STRONG or DEVICE_CREDENTIAL)
        } else {
            setAllowedAuthenticators(BIOMETRIC_STRONG)
            setNegativeButtonText("Use PIN")
        }
    }.build()
    prompt.authenticate(info)
}
