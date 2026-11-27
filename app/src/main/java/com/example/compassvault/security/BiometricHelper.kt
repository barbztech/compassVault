package com.example.compassvault.security

import android.content.Context
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity

/**
 * BiometricHelper provides a clean interface to Android's BiometricPrompt API.
 *
 * Why BiometricPrompt?
 * - It connects directly to the device's hardware fingerprint reader.
 * - Handles all vendor-specific sensor implementations automatically (Samsung, Pixel, Xiaomi, etc.).
 * - Runs in a secure system-level dialog that our app cannot tamper with or fake.
 */
class BiometricHelper(private val activity: FragmentActivity) {

    /**
     * Checks if the user's device has a fingerprint sensor and has enrolled fingerprints.
     */
    fun canAuthenticate(): Boolean {
        val biometricManager = BiometricManager.from(activity)
        return biometricManager.canAuthenticate(
            BiometricManager.Authenticators.BIOMETRIC_STRONG
        ) == BiometricManager.BIOMETRIC_SUCCESS
    }

    /**
     * Shows the official Android Fingerprint dialog.
     */
    fun showBiometricPrompt(
        title: String = "Compass Calibration Verification",
        subtitle: String = "Touch the fingerprint sensor to unlock",
        onSuccess: () -> Unit,
        onError: (String) -> Unit
    ) {
        val executor = ContextCompat.getMainExecutor(activity)

        val promptCallback = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                super.onAuthenticationSucceeded(result)
                onSuccess()
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                super.onAuthenticationError(errorCode, errString)
                onError(errString.toString())
            }

            override fun onAuthenticationFailed() {
                super.onAuthenticationFailed()
                onError("Fingerprint not recognized. Try again.")
            }
        }

        val promptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
            .setNegativeButtonText("Cancel")
            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
            .build()

        val biometricPrompt = BiometricPrompt(activity, executor, promptCallback)
        biometricPrompt.authenticate(promptInfo)
    }
}
