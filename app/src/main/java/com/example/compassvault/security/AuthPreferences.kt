package com.example.compassvault.security

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/**
 * AuthPreferences securely stores 4-digit PINs, decoy PINs, onboarding states,
 * and user security preferences using hardware-backed EncryptedSharedPreferences.
 */
class AuthPreferences(context: Context) {

    private val masterKey = MasterKey.Builder(context)
        .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
        .build()

    private val prefs: SharedPreferences = EncryptedSharedPreferences.create(
        context,
        "vault_auth_prefs",
        masterKey,
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )

    companion object {
        private const val KEY_VAULT_PIN = "vault_pin"
        private const val KEY_DECOY_PIN = "decoy_pin"
        private const val KEY_FAILED_ATTEMPTS = "failed_attempts"
        private const val KEY_INTRUDER_ENABLED = "intruder_enabled"
        private const val KEY_INTRUDER_THRESHOLD = "intruder_threshold"
        private const val KEY_SHAKE_TO_LOCK = "shake_to_lock"
        private const val KEY_FIRST_SETUP_DONE = "first_setup_done"
        private const val KEY_COMPASS_THEME = "compass_theme"

        const val DEFAULT_PIN = "2486" // Default 4-digit Master PIN
        const val DEFAULT_DECOY_PIN = "0000" // Default 4-digit Decoy PIN
    }

    // Approach B: Tracks whether the new user has configured their custom 4-digit PIN
    var isFirstSetupDone: Boolean
        get() = prefs.getBoolean(KEY_FIRST_SETUP_DONE, false)
        set(value) = prefs.edit().putBoolean(KEY_FIRST_SETUP_DONE, value).apply()

    // Exactly 4-digit Master PIN
    var vaultPin: String
        get() = prefs.getString(KEY_VAULT_PIN, DEFAULT_PIN) ?: DEFAULT_PIN
        set(value) = prefs.edit().putString(KEY_VAULT_PIN, value).apply()

    // Exactly 4-digit Decoy PIN
    var decoyPin: String
        get() = prefs.getString(KEY_DECOY_PIN, DEFAULT_DECOY_PIN) ?: DEFAULT_DECOY_PIN
        set(value) = prefs.edit().putString(KEY_DECOY_PIN, value).apply()

    // Panic Trigger: Shake phone to instantly lock
    var isShakeToLockEnabled: Boolean
        get() = prefs.getBoolean(KEY_SHAKE_TO_LOCK, true)
        set(value) = prefs.edit().putBoolean(KEY_SHAKE_TO_LOCK, value).apply()

    // Intruder Selfie Enabled
    var isIntruderCaptureEnabled: Boolean
        get() = prefs.getBoolean(KEY_INTRUDER_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_INTRUDER_ENABLED, value).apply()

    // Failed attempts before taking selfie (2, 3, or 5)
    var intruderThreshold: Int
        get() = prefs.getInt(KEY_INTRUDER_THRESHOLD, 3)
        set(value) = prefs.edit().putInt(KEY_INTRUDER_THRESHOLD, value).apply()

    // Compass Disguise Theme: "tactical", "light", "nautical"
    var compassTheme: String
        get() = prefs.getString(KEY_COMPASS_THEME, "tactical") ?: "tactical"
        set(value) = prefs.edit().putString(KEY_COMPASS_THEME, value).apply()

    var failedAttempts: Int
        get() = prefs.getInt(KEY_FAILED_ATTEMPTS, 0)
        set(value) = prefs.edit().putInt(KEY_FAILED_ATTEMPTS, value).apply()

    fun resetFailedAttempts() {
        failedAttempts = 0
    }

    fun incrementFailedAttempts(): Int {
        val count = failedAttempts + 1
        failedAttempts = count
        return count
    }
}
