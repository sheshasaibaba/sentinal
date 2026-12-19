package com.androidblocker.serious.ui.shield

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.androidblocker.serious.ui.theme.FocusColors
import com.androidblocker.serious.ui.theme.StatusPill
import com.androidblocker.serious.ui.theme.TabularNumStyle
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.ceil

private const val HOLD_DURATION_MS = 3_000

/**
 * Confirmation modal shown before enabling Strict Anti-Tamper Lock.
 * Warns that undoing Strict Lock takes several minutes of uninterrupted effort through the
 * full 8-Layer Unlock Gauntlet, and requires a deliberate 3-second hold-to-confirm gesture.
 */
@Composable
fun StrictModeWarningDialog(
    onDismiss: () -> Unit,
    onConfirmEnable: () -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val latestConfirm by rememberUpdatedState(onConfirmEnable)

    val holdProgress = remember { Animatable(0f) }
    var isHolding by remember { mutableStateOf(false) }
    var confirmed by remember { mutableStateOf(false) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            shape = RoundedCornerShape(20.dp),
            color = FocusColors.SurfaceCard,
            border = BorderStroke(1.dp, FocusColors.Amber.copy(alpha = 0.55f)),
            tonalElevation = 8.dp,
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.radialGradient(
                                colors = listOf(FocusColors.Amber.copy(alpha = 0.32f), Color.Transparent),
                            ),
                        )
                        .border(1.dp, FocusColors.Amber.copy(alpha = 0.7f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Default.WarningAmber,
                        contentDescription = null,
                        tint = FocusColors.Amber,
                        modifier = Modifier.size(28.dp),
                    )
                }

                StatusPill(text = "HIGH COMMITMENT LOCK", accentColor = FocusColors.Amber)

                Text(
                    text = "Strict Lock Takes Time to Undo",
                    style = MaterialTheme.typography.titleLarge,
                    color = FocusColors.TextPrimary,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                )

                Text(
                    text = "Once enabled, disabling Strict Lock or relaxing any rule requires completing the entire 9-Layer Unlock Gauntlet (several minutes of uninterrupted focus). Leaving the screen at any step resets you to Layer 1.",
                    style = MaterialTheme.typography.bodySmall,
                    color = FocusColors.TextSecondary,
                    textAlign = TextAlign.Center,
                )

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(FocusColors.SurfaceElevated)
                        .border(1.dp, FocusColors.HairlineBorder, RoundedCornerShape(12.dp))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "WHAT GETS GUARDED",
                        style = MaterialTheme.typography.labelSmall,
                        color = FocusColors.TextMuted,
                        fontWeight = FontWeight.Bold,
                    )
                    WarningBullet("App daily limits cannot be raised or removed without unlocking")
                    WarningBullet("Blocked apps & websites cannot be deleted without unlocking")
                    WarningBullet("Android Settings anti-tamper & uninstall protection activate")
                    WarningBullet("Gauntlet layers: Password • Easy Game • Pattern • Medium Game • Captcha • Medium Game • 3 Reflection Cards (30s) • Hard Game • 25s Tank + Vow Phrase")
                }

                Spacer(modifier = Modifier.height(2.dp))

                // 3-second Hold-to-Confirm Button
                val progress = holdProgress.value
                val secondsLeft = ceil(((1f - progress) * (HOLD_DURATION_MS / 1000f)).toDouble())
                    .toInt()
                    .coerceIn(1, 3)

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(FocusColors.SurfaceElevated)
                        .border(
                            width = 1.dp,
                            color = if (isHolding) FocusColors.Amber else FocusColors.Indigo.copy(alpha = 0.7f),
                            shape = RoundedCornerShape(12.dp),
                        )
                        .pointerInput(Unit) {
                            var chargeJob: Job? = null
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                if (confirmed) return@awaitEachGesture
                                down.consume()
                                isHolding = true
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)

                                chargeJob?.cancel()
                                chargeJob = scope.launch {
                                    val remainingMs = ((1f - holdProgress.value) * HOLD_DURATION_MS).toInt().coerceAtLeast(1)
                                    holdProgress.animateTo(
                                        targetValue = 1f,
                                        animationSpec = tween(durationMillis = remainingMs, easing = LinearEasing),
                                    )
                                    if (holdProgress.value >= 0.999f && !confirmed) {
                                        confirmed = true
                                        isHolding = false
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        latestConfirm()
                                    }
                                }

                                waitForUpOrCancellation()
                                if (!confirmed) {
                                    isHolding = false
                                    chargeJob.cancel()
                                    scope.launch {
                                        holdProgress.animateTo(
                                            targetValue = 0f,
                                            animationSpec = spring(
                                                dampingRatio = Spring.DampingRatioNoBouncy,
                                                stiffness = Spring.StiffnessMedium,
                                            ),
                                        )
                                    }
                                }
                            }
                        }
                        .testTag("strict_warning_hold_confirm"),
                ) {
                    if (progress > 0.005f) {
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .fillMaxWidth(progress.coerceIn(0f, 1f))
                                .background(
                                    Brush.horizontalGradient(
                                        colors = listOf(FocusColors.Amber, FocusColors.Indigo, FocusColors.Violet),
                                    ),
                                ),
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxSize(),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier
                                .padding(end = 8.dp)
                                .size(18.dp),
                        )
                        Text(
                            text = when {
                                confirmed -> "Activating Strict Lock…"
                                isHolding -> "Keep Holding… ${secondsLeft}s"
                                else -> "Hold 3s to Activate Strict Lock"
                            },
                            style = MaterialTheme.typography.labelLarge.merge(TabularNumStyle),
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }

                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, FocusColors.HairlineBorder),
                ) {
                    Text(
                        text = "Cancel — Keep Off for Now",
                        color = FocusColors.TextSecondary,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
        }
    }
}

@Composable
private fun WarningBullet(text: String) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(
            modifier = Modifier
                .padding(top = 6.dp)
                .size(5.dp)
                .clip(CircleShape)
                .background(FocusColors.Amber),
        )
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = FocusColors.TextSecondary,
        )
    }
}
