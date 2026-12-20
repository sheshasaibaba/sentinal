package com.sentinel.app.ui.gauntlet

import android.os.SystemClock
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.sentinel.app.core.data.security.RecoveryTimerEngine
import com.sentinel.app.core.data.security.RecoveryTimerState
import com.sentinel.app.ui.theme.FocusColors
import com.sentinel.app.ui.theme.GradientButton
import com.sentinel.app.ui.theme.GradientProgressBar
import com.sentinel.app.ui.theme.StatusPill
import com.sentinel.app.ui.theme.TabularNumStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Dual anti-abuse credential recovery modal opened from Layer 1 or Layer 2:
 * 1. Immediate reset using the 16-character offline Recovery Passcode (paste allowed).
 * 2. Reboot-safe, offline-safe 24-hour Time-Locked Recovery timer.
 */
@Composable
fun CredentialRecoveryDialog(
    hasRecoveryKeyConfigured: Boolean,
    recoveryTimer: RecoveryTimerState,
    verifyRecoveryKey: (String) -> Boolean,
    onStart24HourTimer: () -> Unit,
    onRecoveryAuthorized: () -> Unit,
    onDismiss: () -> Unit,
) {
    var keyInput by remember { mutableStateOf("") }
    var isVerifying by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var keyError by remember { mutableStateOf<String?>(null) }

    var nowElapsed by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    var nowEpoch by remember { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(recoveryTimer.isActive) {
        while (recoveryTimer.isActive) {
            nowElapsed = SystemClock.elapsedRealtime()
            nowEpoch = System.currentTimeMillis()
            delay(1_000L)
        }
    }

    val remainingMs = RecoveryTimerEngine.remainingMs(recoveryTimer, nowElapsed, nowEpoch)
    val progress = RecoveryTimerEngine.progressFraction(recoveryTimer, nowElapsed, nowEpoch)
    val isTimerReady = RecoveryTimerEngine.isReadyToReset(recoveryTimer, nowElapsed, nowEpoch)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp),
            shape = RoundedCornerShape(20.dp),
            color = FocusColors.SurfaceCard,
            border = BorderStroke(1.dp, FocusColors.HairlineBorder),
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text(
                    text = "Recover Password & Pattern",
                    style = MaterialTheme.typography.titleLarge,
                    color = FocusColors.TextPrimary,
                    fontWeight = FontWeight.Bold,
                )

                // Option 1: 16-Character Offline Recovery Passcode
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(FocusColors.SurfaceElevated)
                        .border(1.dp, FocusColors.HairlineBorder, RoundedCornerShape(14.dp))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Key,
                            contentDescription = null,
                            tint = FocusColors.Indigo,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = "Option 1: Recovery code",
                            style = MaterialTheme.typography.titleSmall,
                            color = FocusColors.TextPrimary,
                            fontWeight = FontWeight.Bold,
                        )
                    }

                    if (hasRecoveryKeyConfigured) {
                        Text(
                            text = "Enter or paste the 16-character Recovery Passcode you saved during setup.",
                            style = MaterialTheme.typography.labelSmall,
                            color = FocusColors.TextSecondary,
                        )
                        OutlinedTextField(
                            value = keyInput,
                            onValueChange = {
                                keyInput = it.uppercase().take(24)
                                keyError = null
                            },
                            placeholder = { Text("XXXX-XXXX-XXXX-XXXX", color = FocusColors.TextMuted) },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = FocusColors.Indigo,
                                unfocusedBorderColor = FocusColors.HairlineBorder,
                                focusedTextColor = FocusColors.TextPrimary,
                                unfocusedTextColor = FocusColors.TextPrimary,
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (keyError != null) {
                            Text(text = keyError!!, color = FocusColors.Rose, style = MaterialTheme.typography.labelSmall)
                        }
                        GradientButton(
                            onClick = {
                                if (isVerifying) return@GradientButton
                                isVerifying = true
                                val candidate = keyInput
                                scope.launch {
                                    val matched = withContext(Dispatchers.Default) { verifyRecoveryKey(candidate) }
                                    isVerifying = false
                                    if (matched) {
                                        onRecoveryAuthorized()
                                    } else {
                                        keyError = "Invalid Recovery Passcode."
                                    }
                                }
                            },
                            enabled = !isVerifying,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(if (isVerifying) "Verifying…" else "Verify Passcode & Reset", fontWeight = FontWeight.SemiBold)
                        }
                    } else {
                        Text(
                            text = "No recovery code was saved for your current login. Use the 24-hour wait below, and Sentinel will create a new recovery code when you reset.",
                            style = MaterialTheme.typography.labelSmall,
                            color = FocusColors.TextSecondary,
                        )
                    }
                }

                HorizontalDivider(color = FocusColors.HairlineBorder)

                // Option 2: Reboot-Safe 24-Hour Time-Locked Recovery
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(FocusColors.SurfaceElevated)
                        .border(
                            1.dp,
                            if (isTimerReady) FocusColors.Emerald.copy(alpha = 0.6f) else FocusColors.Amber.copy(alpha = 0.45f),
                            RoundedCornerShape(14.dp),
                        )
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Timer,
                                contentDescription = null,
                                tint = if (isTimerReady) FocusColors.Emerald else FocusColors.Amber,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = "Option 2: 24-hour wait",
                                style = MaterialTheme.typography.titleSmall,
                                color = FocusColors.TextPrimary,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        if (recoveryTimer.isActive) {
                            StatusPill(
                                text = if (isTimerReady) "READY" else "ACTIVE",
                                accentColor = if (isTimerReady) FocusColors.Emerald else FocusColors.Amber,
                            )
                        }
                    }

                    when {
                        !recoveryTimer.isActive -> {
                            Text(
                                text = "Lost your recovery code too? Start a 24-hour wait timer. Your progress stays saved if your phone restarts or goes offline.",
                                style = MaterialTheme.typography.labelSmall,
                                color = FocusColors.TextSecondary,
                            )
                            OutlinedButton(
                                onClick = onStart24HourTimer,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp),
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, FocusColors.Amber.copy(alpha = 0.7f)),
                            ) {
                                Text(
                                    text = "Start 24-Hour Recovery Timer",
                                    color = FocusColors.Amber,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                        !isTimerReady -> {
                            Text(
                                text = RecoveryTimerEngine.formatRemaining(remainingMs),
                                style = MaterialTheme.typography.headlineSmall.merge(TabularNumStyle),
                                color = FocusColors.Amber,
                                fontWeight = FontWeight.Bold,
                            )
                            GradientProgressBar(progress = progress, height = 7.dp)
                            Text(
                                text = "Countdown continues offline and survives phone restarts. Return here once the 24 hours complete to set a new Password & Pattern.",
                                style = MaterialTheme.typography.labelSmall,
                                color = FocusColors.TextSecondary,
                            )
                        }
                        else -> {
                            Text(
                                text = "Your 24-hour waiting period is complete. You can now set a new Master Password, 3×3 Pattern, and copyable Recovery Passcode.",
                                style = MaterialTheme.typography.labelSmall,
                                color = FocusColors.Emerald,
                            )
                            GradientButton(
                                onClick = onRecoveryAuthorized,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("Reset Password & Pattern Now", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }

                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(46.dp),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, FocusColors.HairlineBorder),
                ) {
                    Text("Close", color = FocusColors.TextSecondary)
                }
            }
        }
    }
}
