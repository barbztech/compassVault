package com.example.compassvault.compass

import android.widget.Toast
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.compassvault.intruder.IntruderCapture
import com.example.compassvault.security.AuthPreferences
import com.example.compassvault.security.BiometricHelper
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * CompassScreen: The full camouflage front-end of the application.
 * Looks and acts 100% like a genuine outdoor navigation compass.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CompassScreen(
    orientation: CompassOrientation,
    authPreferences: AuthPreferences,
    intruderCapture: IntruderCapture,
    onUnlockVault: (isDecoy: Boolean) -> Unit
) {
    val context = LocalContext.current
    val activity = context as? FragmentActivity
    val lifecycleOwner = LocalLifecycleOwner.current

    var showWaypointDialog by remember { mutableStateOf(false) }
    var targetWaypointHeading by remember { mutableStateOf<Float?>(null) }

    // Smooth compass rotation
    val animatedAzimuth by animateFloatAsState(
        targetValue = orientation.azimuthDegrees,
        animationSpec = tween(durationMillis = 150),
        label = "azimuthAnim"
    )

    val themeColors = remember(authPreferences.compassTheme) {
        when (authPreferences.compassTheme) {
            "light" -> CompassThemeColors(
                background = Color(0xFFF8FAFC),
                dialBackground = Color(0xFFFFFFFF),
                dialBorder = Color(0xFFCBD5E1),
                primaryText = Color(0xFF0F172A),
                accent = Color(0xFF0284C7),
                cardinalText = Color(0xFF0284C7),
                northColor = Color(0xFFDC2626),
                tickColor = Color(0xFF94A3B8),
                cardBackground = Color(0xFFF1F5F9),
                topBarBackground = Color(0xFFE2E8F0)
            )
            "nautical" -> CompassThemeColors(
                background = Color(0xFF0A192F),
                dialBackground = Color(0xFF172A45),
                dialBorder = Color(0xFFD4AF37),
                primaryText = Color(0xFFF3E5AB),
                accent = Color(0xFFD4AF37),
                cardinalText = Color(0xFFD4AF37),
                northColor = Color(0xFFE63946),
                tickColor = Color(0xFF8892B0),
                cardBackground = Color(0xFF172A45),
                topBarBackground = Color(0xFF0A192F)
            )
            else -> CompassThemeColors( // Tactical
                background = Color(0xFF0B0F19),
                dialBackground = Color(0xFF131D31),
                dialBorder = Color(0xFF1E293B),
                primaryText = Color.White,
                accent = Color(0xFF38BDF8),
                cardinalText = Color(0xFF38BDF8),
                northColor = Color(0xFFEF4444),
                tickColor = Color(0xFF475569),
                cardBackground = Color(0xFF131D31),
                topBarBackground = Color(0xFF0F172A)
            )
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        "Precision Compass",
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                        color = themeColors.primaryText
                    )
                },
                actions = {
                    // Option 1 Secret Gate: Disguised as "Set Waypoint / Target Heading"
                    IconButton(onClick = { showWaypointDialog = true }) {
                        Icon(
                            imageVector = Icons.Default.MyLocation,
                            contentDescription = "Set Target Heading",
                            tint = themeColors.accent
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = themeColors.topBarBackground
                )
            )
        },
        containerColor = themeColors.background
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Heading Digital Display
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(top = 8.dp)
            ) {
                Text(
                    text = "${orientation.azimuthDegrees.roundToInt()}°",
                    fontSize = 58.sp,
                    fontWeight = FontWeight.Black,
                    fontFamily = FontFamily.Monospace,
                    color = themeColors.primaryText
                )
                Text(
                    text = orientation.directionText,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    color = themeColors.cardinalText,
                    letterSpacing = 2.sp
                )
            }

            // The Compass Dial
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(310.dp)
                    .clip(CircleShape)
                    .background(themeColors.dialBackground)
                    .border(3.dp, themeColors.dialBorder, CircleShape)
            ) {
                // Rotating dial face
                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .rotate(-animatedAzimuth)
                ) {
                    val center = Offset(size.width / 2, size.height / 2)
                    val radius = size.minDimension / 2 - 20.dp.toPx()

                    // Draw degree ticks
                    for (angle in 0 until 360 step 5) {
                        val isMajor = angle % 30 == 0
                        val isCardinal = angle % 90 == 0
                        val tickLength = if (isCardinal) 22.dp.toPx() else if (isMajor) 14.dp.toPx() else 7.dp.toPx()
                        val tickColor = when {
                            angle == 0 -> Color(0xFFEF4444) // North is Red
                            isCardinal -> Color(0xFFE2E8F0)
                            isMajor -> Color(0xFF94A3B8)
                            else -> Color(0xFF475569)
                        }

                        val rad = Math.toRadians(angle.toDouble())
                        val startX = center.x + (radius - tickLength) * sin(rad).toFloat()
                        val startY = center.y - (radius - tickLength) * cos(rad).toFloat()
                        val endX = center.x + radius * sin(rad).toFloat()
                        val endY = center.y - radius * cos(rad).toFloat()

                        drawLine(
                            color = tickColor,
                            start = Offset(startX, startY),
                            end = Offset(endX, endY),
                            strokeWidth = if (isCardinal) 3.5f else 2f
                        )
                    }

                    // Draw Waypoint Marker if set
                    targetWaypointHeading?.let { waypointAngle ->
                        val rad = Math.toRadians(waypointAngle.toDouble())
                        val wpX = center.x + (radius - 35.dp.toPx()) * sin(rad).toFloat()
                        val wpY = center.y - (radius - 35.dp.toPx()) * cos(rad).toFloat()
                        drawCircle(
                            color = Color(0xFFF59E0B),
                            radius = 6.dp.toPx(),
                            center = Offset(wpX, wpY)
                        )
                    }
                }

                // Center Needle (Pointing straight Up relative to device)
                Canvas(modifier = Modifier.size(240.dp)) {
                    val center = Offset(size.width / 2, size.height / 2)
                    val needlePath = Path().apply {
                        moveTo(center.x, center.y - 95.dp.toPx())
                        lineTo(center.x + 10.dp.toPx(), center.y)
                        lineTo(center.x, center.y + 15.dp.toPx())
                        lineTo(center.x - 10.dp.toPx(), center.y)
                        close()
                    }
                    drawPath(needlePath, color = Color(0xFFEF4444))

                    // Center pivot point
                    drawCircle(Color(0xFF0F172A), radius = 10.dp.toPx(), center = center)
                    drawCircle(Color(0xFFE2E8F0), radius = 4.dp.toPx(), center = center)
                }
            }

            // Tactical Navigation Metadata
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = Color(0xFF131D31),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 16.dp, horizontal = 20.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    NavigationMetric(
                        label = "PITCH",
                        value = "${orientation.pitch.roundToInt()}°"
                    )
                    NavigationMetric(
                        label = "ROLL",
                        value = "${orientation.roll.roundToInt()}°"
                    )
                    NavigationMetric(
                        label = "WAYPOINT",
                        value = targetWaypointHeading?.let { "${it.roundToInt()}°" } ?: "NONE"
                    )
                }
            }
        }
    }

    // The Secret Waypoint Dialog (Option 1 Trigger)
    if (showWaypointDialog) {
        var inputCode by remember { mutableStateOf("") }
        var errorMessage by remember { mutableStateOf<String?>(null) }

        AlertDialog(
            onDismissRequest = { showWaypointDialog = false },
            title = {
                Text(
                    "Set Target Waypoint",
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
            },
            text = {
                Column {
                    Text(
                        "Enter azimuth bearing (0° - 360°) or navigation coordinate code:",
                        fontSize = 14.sp,
                        color = Color(0xFF94A3B8)
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    OutlinedTextField(
                        value = inputCode,
                        onValueChange = { inputCode = it },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        label = { Text("Heading / Code") },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Color(0xFF38BDF8),
                            unfocusedBorderColor = Color(0xFF475569),
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )

                    errorMessage?.let { error ->
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(error, color = Color(0xFFEF4444), fontSize = 12.sp)
                    }

                    // Biometric fingerprint option right on the dialog
                    if (activity != null) {
                        val biometricHelper = remember { BiometricHelper(activity) }
                        if (biometricHelper.canAuthenticate()) {
                            Spacer(modifier = Modifier.height(14.dp))
                            OutlinedButton(
                                onClick = {
                                    biometricHelper.showBiometricPrompt(
                                        title = "Compass Sensor Verification",
                                        subtitle = "Verify fingerprint to proceed",
                                        onSuccess = {
                                            showWaypointDialog = false
                                            authPreferences.resetFailedAttempts()
                                            onUnlockVault(false)
                                        },
                                        onError = {
                                            errorMessage = it
                                        }
                                    )
                                },
                                modifier = Modifier.fillMaxWidth(),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = Color(0xFF38BDF8)
                                )
                            ) {
                                Icon(
                                    Icons.Default.Fingerprint,
                                    contentDescription = "Fingerprint",
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Sensor Calibration (Biometric)")
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val entered = inputCode.trim()

                        // Secret Gate Check: Real Vault PIN
                        if (entered == authPreferences.vaultPin) {
                            authPreferences.resetFailedAttempts()
                            showWaypointDialog = false
                            onUnlockVault(false)
                            return@Button
                        }

                        // Decoy Gate Check: Decoy PIN
                        if (entered == authPreferences.decoyPin) {
                            showWaypointDialog = false
                            onUnlockVault(true)
                            return@Button
                        }

                        // Check if it's a normal compass angle (0 to 360)
                        val angle = entered.toFloatOrNull()
                        if (angle != null && angle in 0f..360f) {
                            targetWaypointHeading = angle
                            showWaypointDialog = false
                            Toast.makeText(context, "Waypoint set to ${angle.roundToInt()}°", Toast.LENGTH_SHORT).show()
                        } else {
                            errorMessage = "Invalid waypoint heading (0-360)."
                        }

                        // Check failed attempts count for Intruder Selfie
                        val failed = authPreferences.incrementFailedAttempts()
                        if (failed >= authPreferences.intruderThreshold && authPreferences.isIntruderCaptureEnabled) {
                            intruderCapture.captureIntruderSelfie(lifecycleOwner) { success ->
                                // Silently captured in background
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFF38BDF8)
                    )
                ) {
                    Text("Apply", color = Color(0xFF0F172A), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showWaypointDialog = false }) {
                    Text("Cancel", color = Color(0xFF94A3B8))
                }
            },
            containerColor = Color(0xFF1E293B)
        )
    }
}

data class CompassThemeColors(
    val background: Color,
    val dialBackground: Color,
    val dialBorder: Color,
    val primaryText: Color,
    val accent: Color,
    val cardinalText: Color,
    val northColor: Color,
    val tickColor: Color,
    val cardBackground: Color,
    val topBarBackground: Color
)

@Composable
fun NavigationMetric(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            color = Color(0xFF64748B),
            fontFamily = FontFamily.Monospace
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = value,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            color = Color(0xFFF8FAFC),
            fontFamily = FontFamily.Monospace
        )
    }
}
