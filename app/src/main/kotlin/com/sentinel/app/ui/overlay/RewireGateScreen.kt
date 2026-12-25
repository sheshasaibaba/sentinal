package com.sentinel.app.ui.overlay

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.sentinel.app.core.data.rewire.RewirePhase
import com.sentinel.app.core.data.rewire.RewireState
import com.sentinel.app.ui.theme.FocusColors
import com.sentinel.app.ui.theme.GradientButton
import com.sentinel.app.ui.theme.ShadcnCard
import com.sentinel.app.ui.theme.StatusPill
import kotlinx.coroutines.delay

@Composable
fun RewireGateScreen(
    displayName: String,
    state: RewireState,
    phase: RewirePhase,
    reason: String,
    initialCountdownSec: Int,
    initialCooldownRemainingSec: Long,
    webFallbackUrl: String?,
    passesRemaining: Int,
    onBackOutHome: () -> Unit,
    onSwapToWeb: (String) -> Unit,
    onContinueMindful: (intention: String) -> Unit,
    onConsumePass: (intention: String) -> Unit,
    onLogSlip: (intention: String, hold48h: Boolean) -> Unit,
) {
    var countdownSec by remember(initialCountdownSec, state) {
        mutableIntStateOf(initialCountdownSec.coerceAtLeast(0))
    }
    var cooldownSec by remember(initialCooldownRemainingSec, state) {
        mutableLongStateOf(initialCooldownRemainingSec.coerceAtLeast(0L))
    }
    var intention by remember { mutableStateOf("") }
    var holdPhase48h by remember { mutableStateOf(true) }

    LaunchedEffect(state, initialCountdownSec) {
        while (countdownSec > 0) {
            delay(1000L)
            countdownSec -= 1
        }
    }

    LaunchedEffect(state, initialCooldownRemainingSec) {
        while (cooldownSec > 0L) {
            delay(1000L)
            cooldownSec -= 1L
        }
    }

    val accent = when (state) {
        RewireState.WEB_ONLY_WINDOW -> FocusColors.Emerald
        RewireState.COOLDOWN -> FocusColors.Amber
        else -> FocusColors.Indigo
    }

    val badgeLabel = when (state) {
        RewireState.FRICTION_GATE -> "REWIRE · PHASE ${phase.level} PAUSE"
        RewireState.WEB_ONLY_WINDOW -> "REWIRE · PHASE ${phase.level} WEB WINDOW"
        RewireState.COOLDOWN -> "REWIRE · PHASE ${phase.level} COOLDOWN"
        else -> "REWIRE MODE"
    }

    Scaffold(containerColor = FocusColors.Canvas) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 22.dp),
            contentAlignment = Alignment.Center,
        ) {
            ShadcnCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                borderColor = accent.copy(alpha = 0.55f),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Psychology,
                        contentDescription = null,
                        tint = accent,
                    )

                    StatusPill(text = badgeLabel, accentColor = accent)

                    Text(
                        text = displayName,
                        style = MaterialTheme.typography.headlineSmall,
                        color = FocusColors.TextPrimary,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                    )

                    Text(
                        text = reason,
                        style = MaterialTheme.typography.bodyMedium,
                        color = FocusColors.TextSecondary,
                        textAlign = TextAlign.Center,
                    )

                    if (state == RewireState.COOLDOWN && cooldownSec > 0L) {
                        val mins = cooldownSec / 60L
                        val secs = cooldownSec % 60L
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(FocusColors.SurfaceElevated)
                                .border(1.dp, FocusColors.HairlineBorder, RoundedCornerShape(12.dp))
                                .padding(16.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "Cooldown: %02d:%02d".format(mins, secs),
                                style = MaterialTheme.typography.titleLarge,
                                color = FocusColors.Amber,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }

                    if (state == RewireState.FRICTION_GATE || state == RewireState.WEB_ONLY_WINDOW) {
                        if (countdownSec > 0) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(FocusColors.SurfaceElevated)
                                    .border(1.dp, FocusColors.HairlineBorder, RoundedCornerShape(12.dp))
                                    .padding(14.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = "Take a breath… ${countdownSec}s",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = FocusColors.TextPrimary,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }

                        OutlinedTextField(
                            value = intention,
                            onValueChange = { if (it.length <= 100) intention = it.replace("\n", " ") },
                            label = { Text("1-line intention (why open now?)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    Spacer(modifier = Modifier.height(4.dp))

                    // Primary healthy action: Swap to Web or Back Out Home
                    if (state == RewireState.WEB_ONLY_WINDOW && !webFallbackUrl.isNullOrBlank()) {
                        GradientButton(
                            onClick = { onSwapToWeb(webFallbackUrl) },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Language,
                                contentDescription = null,
                                modifier = Modifier.padding(end = 8.dp),
                            )
                            Text("Open Web Version Instead", fontWeight = FontWeight.SemiBold)
                        }
                    }

                    GradientButton(
                        onClick = onBackOutHome,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Home,
                            contentDescription = null,
                            modifier = Modifier.padding(end = 8.dp),
                        )
                        Text("Back Out & Return Home", fontWeight = FontWeight.SemiBold)
                    }

                    // Mindful continue / pass / non-punitive slip once countdown completes
                    val ready = countdownSec <= 0
                    if (state == RewireState.FRICTION_GATE) {
                        if (phase == RewirePhase.PHASE_4 && passesRemaining > 0) {
                            OutlinedButton(
                                onClick = { onConsumePass(intention) },
                                enabled = ready,
                                modifier = Modifier.fillMaxWidth().height(48.dp),
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, FocusColors.HairlineBorder),
                            ) {
                                Text(
                                    text = if (ready) "Use 1 Pass ($passesRemaining left)" else "Wait ${countdownSec}s…",
                                    color = FocusColors.TextPrimary,
                                )
                            }
                        } else if (phase == RewirePhase.PHASE_1 || phase == RewirePhase.PHASE_3) {
                            OutlinedButton(
                                onClick = { onContinueMindful(intention) },
                                enabled = ready && intention.isNotBlank(),
                                modifier = Modifier.fillMaxWidth().height(48.dp),
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, FocusColors.HairlineBorder),
                            ) {
                                Text(
                                    text = when {
                                        !ready -> "Wait ${countdownSec}s…"
                                        intention.isBlank() -> "Enter intention to continue"
                                        else -> "Continue Mindfully"
                                    },
                                    color = FocusColors.TextPrimary,
                                )
                            }
                        }
                    }

                    // Non-punitive slip option (never resets back to Phase 1)
                    if (state != RewireState.COOLDOWN || cooldownSec <= 0L) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = holdPhase48h,
                                onCheckedChange = { holdPhase48h = it },
                            )
                            Text(
                                text = "Hold Phase ${phase.level} for 48h on slip (no reset)",
                                style = MaterialTheme.typography.bodySmall,
                                color = FocusColors.TextSecondary,
                            )
                        }

                        OutlinedButton(
                            onClick = { onLogSlip(intention, holdPhase48h) },
                            enabled = ready,
                            modifier = Modifier.fillMaxWidth().height(46.dp),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, FocusColors.HairlineBorder),
                        ) {
                            Text(
                                text = "Log Slip & Continue",
                                color = FocusColors.TextSecondary,
                            )
                        }
                    }
                }
            }
        }
    }
}
