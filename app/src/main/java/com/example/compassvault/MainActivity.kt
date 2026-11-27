package com.example.compassvault

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.example.compassvault.compass.CompassScreen
import com.example.compassvault.compass.CompassSensorManager
import com.example.compassvault.data.VaultRepository
import com.example.compassvault.intruder.IntruderCapture
import com.example.compassvault.security.AuthPreferences
import com.example.compassvault.security.CryptoManager
import com.example.compassvault.ui.theme.CompassVaultTheme
import com.example.compassvault.vault.VaultScreen

class MainActivity : FragmentActivity() {

    private lateinit var compassSensorManager: CompassSensorManager
    private lateinit var cryptoManager: CryptoManager
    private lateinit var authPreferences: AuthPreferences
    private lateinit var vaultRepository: VaultRepository
    private lateinit var intruderCapture: IntruderCapture
    private lateinit var shakeDetector: com.example.compassvault.security.ShakeDetector

    // Lock state: If true, user is inside the vault. If false, shows the compass.
    private val isVaultUnlockedState = mutableStateOf(false)
    private val isDecoyState = mutableStateOf(false)

    // Flag indicating whether an external activity (file/photo picker or system dialog) is currently active.
    private var isExpectingResult = false

    private val screenOffReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_SCREEN_OFF) {
                isVaultUnlockedState.value = false
                isExpectingResult = false
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // 1. ANTI-SNOOP: Block screenshots, screen recording, and hide app switcher thumbnail
        window.setFlags(
            WindowManager.LayoutParams.FLAG_SECURE,
            WindowManager.LayoutParams.FLAG_SECURE
        )

        // Register screen-off broadcast receiver to lock immediately on screen lock
        val filter = IntentFilter(Intent.ACTION_SCREEN_OFF)
        registerReceiver(screenOffReceiver, filter)

        // 2. Initialize Managers
        compassSensorManager = CompassSensorManager(this)
        cryptoManager = CryptoManager(this)
        authPreferences = AuthPreferences(this)
        vaultRepository = VaultRepository(this, cryptoManager)
        intruderCapture = IntruderCapture(this)

        // 3. Initialize Panic Shake-to-Lock detector
        shakeDetector = com.example.compassvault.security.ShakeDetector(this) {
            if (isVaultUnlockedState.value && authPreferences.isShakeToLockEnabled) {
                runOnUiThread {
                    isVaultUnlockedState.value = false
                    android.widget.Toast.makeText(this, "Vault locked (Panic Shake)", android.widget.Toast.LENGTH_SHORT).show()
                }
            }
        }

        // 4. Request Camera permission for Intruder Selfie silently
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
            != PackageManager.PERMISSION_GRANTED
        ) {
            ActivityCompat.requestPermissions(
                this,
                arrayOf(Manifest.permission.CAMERA),
                101
            )
        }

        enableEdgeToEdge()

        setContent {
            CompassVaultTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = Color(0xFF0B0F19)
                ) {
                    val orientation by compassSensorManager.orientation.collectAsState()
                    val isUnlocked = isVaultUnlockedState.value
                    val isDecoy = isDecoyState.value

                    if (!isUnlocked) {
                        // FRONT-END CAMOUFLAGE: Working outdoor compass
                        CompassScreen(
                            orientation = orientation,
                            authPreferences = authPreferences,
                            intruderCapture = intruderCapture,
                            onUnlockVault = { decoyMode ->
                                isDecoyState.value = decoyMode
                                isVaultUnlockedState.value = true
                            }
                        )
                    } else {
                        // Intercept Back button: Pressing back locks the app and returns to compass
                        BackHandler {
                            isVaultUnlockedState.value = false
                        }

                        // SECURE VAULT INTERFACE
                        VaultScreen(
                            isDecoy = isDecoy,
                            repository = vaultRepository,
                            cryptoManager = cryptoManager,
                            authPreferences = authPreferences,
                            intruderCapture = intruderCapture,
                            onExpectingResult = { isExpectingResult = it },
                            onLockApp = {
                                isVaultUnlockedState.value = false
                            }
                        )
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        compassSensorManager.startListening()
        shakeDetector.start()
        isExpectingResult = false
    }

    override fun onPause() {
        super.onPause()
        compassSensorManager.stopListening()
        shakeDetector.stop()
    }

    override fun onStop() {
        super.onStop()
        // AUTO-LOCK: When app is minimized or navigated away, lock immediately!
        // But do NOT lock if an external system picker or dialog is currently expecting a result.
        if (!isExpectingResult) {
            isVaultUnlockedState.value = false
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        try {
            unregisterReceiver(screenOffReceiver)
        } catch (_: Exception) { }
    }
}
