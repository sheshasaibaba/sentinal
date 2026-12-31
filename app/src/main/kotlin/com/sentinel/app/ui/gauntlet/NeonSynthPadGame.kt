package com.sentinel.app.ui.gauntlet

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.sentinel.app.ui.theme.FocusColors
import com.sentinel.app.ui.theme.StatusPill
import com.sentinel.app.ui.theme.TabularNumStyle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.security.SecureRandom

private val ElectricCyan = Color(0xFF06B6D4)
private val ElectricAmber = Color(0xFFF59E0B)
private val Ultraviolet = Color(0xFF8B5CF6)
private val LaserLime = Color(0xFF84CC16)
private val PadLipDark = Color(0xFF09090B)

/**
 * Mini-Game 1: "Neon Synth Pad"
 * 6-stage escalating SecureRandom sequence (1 tile -> 6 tiles) on a 3x3 raised 3D drum pad grid.
 * Red/Rose is strictly reserved for mistakes (never used as a normal pad color) and mistakes
 * pause 1.5s with a clear red alert before starting the new pattern.
 */
@Composable
fun NeonSynthPadGame(
    onCompleted: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val totalStages = 6
    val secureRandom = remember { SecureRandom() }
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    // Strictly non-red accents so RED (FocusColors.Rose) is 100% unambiguous for mistakes.
    val padAccents = remember {
        listOf(
            ElectricCyan, Ultraviolet, LaserLime,
            ElectricAmber, ElectricCyan, Ultraviolet,
            LaserLime, ElectricAmber, ElectricCyan,
        )
    }

    var stage by remember { mutableIntStateOf(1) }
    var sequence by remember { mutableStateOf<List<Int>>(emptyList()) }
    var activePad by remember { mutableIntStateOf(-1) }
    var errorPad by remember { mutableIntStateOf(-1) }
    var inputIndex by remember { mutableIntStateOf(0) }
    var isWatching by remember { mutableStateOf(true) }
    var stageCleared by remember { mutableStateOf(false) }
    var replayKey by remember { mutableIntStateOf(0) }

    LaunchedEffect(stage, replayKey) {
        isWatching = true
        inputIndex = 0
        errorPad = -1

        val nextSeq = List(stage) { secureRandom.nextInt(9) }
        sequence = nextSeq

        delay(420L)
        for (padIndex in nextSeq) {
            activePad = padIndex
            delay(420L)
            activePad = -1
            delay(160L)
        }
        isWatching = false
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Top HUD: 7 glowing stage pips + WATCH SEQUENCE / YOUR TURN badge
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                for (pip in 1..totalStages) {
                    val pipColor by animateColorAsState(
                        targetValue = when {
                            pip < stage -> FocusColors.Emerald
                            pip == stage -> ElectricCyan
                            else -> FocusColors.HairlineBorder
                        },
                        label = "stage_pip",
                    )
                    Box(
                        modifier = Modifier
                            .size(if (pip == stage) 10.dp else 8.dp)
                            .clip(CircleShape)
                            .background(pipColor),
                    )
                }
                Text(
                    text = "$stage/$totalStages",
                    style = MaterialTheme.typography.labelMedium.merge(TabularNumStyle),
                    color = FocusColors.TextSecondary,
                    modifier = Modifier.padding(start = 6.dp),
                )
            }

            StatusPill(
                text = when {
                    errorPad >= 0 -> "WRONG PAD! RESETTING…"
                    stageCleared -> "NICE! NEXT ROUND…"
                    isWatching -> "WATCH SEQUENCE"
                    else -> "YOUR TURN ($inputIndex/${sequence.size})"
                },
                accentColor = when {
                    errorPad >= 0 -> FocusColors.Rose
                    stageCleared -> FocusColors.Emerald
                    isWatching -> FocusColors.Amber
                    else -> LaserLime
                },
            )
        }

        // Machined Recessed 3x3 MPC Synth Pad Chassis
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .recessedHardwareTray(
                    cornerRadius = 18.dp,
                    showScrews = true,
                    accentBorder = if (errorPad >= 0) FocusColors.Rose else FocusColors.HairlineBorder,
                )
                .padding(16.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                for (row in 0 until 3) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        for (col in 0 until 3) {
                            val idx = row * 3 + col
                            val accent = padAccents[idx]
                            val isLit = activePad == idx
                            val isErr = errorPad == idx

                            SynthDrumPad(
                                padNumber = idx + 1,
                                accentColor = if (isErr) FocusColors.Rose else accent,
                                isDepressed = isLit || isErr,
                                isError = isErr,
                                enabled = !isWatching && errorPad < 0 && sequence.isNotEmpty(),
                                onTap = {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    if (sequence.getOrNull(inputIndex) == idx) {
                                        activePad = idx
                                        val nextIdx = inputIndex + 1
                                        inputIndex = nextIdx
                                        scope.launch {
                                            delay(170L)
                                            if (activePad == idx) activePad = -1
                                        }
                                        if (nextIdx >= sequence.size) {
                                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                            if (stage >= totalStages) {
                                                onCompleted()
                                            } else {
                                                isWatching = true
                                                stageCleared = true
                                                scope.launch {
                                                    delay(1_500L)
                                                    stageCleared = false
                                                    stage += 1
                                                }
                                            }
                                        }
                                    } else {
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        errorPad = idx
                                        isWatching = true
                                        scope.launch {
                                            // Full 1.5s mistake pause so the error is unmistakable before the new pattern starts
                                            delay(1_500L)
                                            errorPad = -1
                                            replayKey += 1
                                        }
                                    }
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .aspectRatio(1f),
                            )
                        }
                    }
                }
            }
        }

        Text(
            text = if (errorPad >= 0) {
                "Wrong pad. Get ready for a new sequence."
            } else {
                "Repeat the 6 escalating neon synth sequences to unlock the next layer."
            },
            style = MaterialTheme.typography.bodySmall,
            color = if (errorPad >= 0) FocusColors.Rose else FocusColors.TextSecondary,
            fontWeight = if (errorPad >= 0) FontWeight.SemiBold else FontWeight.Normal,
        )
    }
}

@Composable
private fun SynthDrumPad(
    padNumber: Int,
    accentColor: Color,
    isDepressed: Boolean,
    isError: Boolean,
    enabled: Boolean,
    onTap: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val pressOffsetY by animateDpAsState(
        targetValue = if (isDepressed) 5.dp else 0.dp,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessHigh,
        ),
        label = "pad_press_y",
    )
    val glowAlpha by animateFloatAsState(
        targetValue = if (isDepressed) 1f else 0f,
        animationSpec = tween(durationMillis = 150),
        label = "pad_glow",
    )
    val rippleProgress by animateFloatAsState(
        targetValue = if (isDepressed) 1f else 0f,
        animationSpec = tween(durationMillis = 260),
        label = "pad_ripple",
    )

    val padShape = remember { RoundedCornerShape(13.dp) }
    val innerFaceShape = remember { RoundedCornerShape(9.dp) }
    val interactionSource = remember { MutableInteractionSource() }

    Box(
        modifier = modifier.clickable(
            enabled = enabled,
            interactionSource = interactionSource,
            indication = null,
            onClick = onTap,
        ),
    ) {
        // 3D Bottom Skirt Lip (5.dp machined dark chassis seat)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = 5.dp)
                .clip(padShape)
                .background(PadLipDark)
                .border(1.dp, accentColor.copy(alpha = if (isDepressed) 0.7f else 0.28f), padShape),
        )

        // Raised Carbon-Bezel & Matte Silicone MPC Pad Face
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = 5.dp)
                .offset { IntOffset(0, pressOffsetY.roundToPx()) }
                .clip(padShape)
                .materialSurface(
                    shape = padShape,
                    base = Color(0xFF23232B),
                    material = SurfaceMaterial.CARBON_WEAVE,
                    seed = padNumber * 47,
                    bevelIntensity = 1.1f,
                )
                .border(
                    width = if (isDepressed) 2.dp else 1.2.dp,
                    color = accentColor.copy(alpha = if (isDepressed) 1f else 0.45f),
                    shape = padShape,
                )
                .padding(5.dp),
            contentAlignment = Alignment.Center,
        ) {
            // Inner Tactile Matte Rubber Pad Cap
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(innerFaceShape)
                    .materialSurface(
                        shape = innerFaceShape,
                        base = Color(0xFF1A1A21),
                        material = SurfaceMaterial.MATTE_RUBBER,
                        seed = padNumber * 101,
                        bevelIntensity = 0.7f,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                // Draw-phase diffused LED glow & shockwave ring
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val ga = glowAlpha
                    val rp = rippleProgress
                    if (ga > 0.01f) {
                        drawRect(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    accentColor.copy(alpha = 0.85f * ga),
                                    accentColor.copy(alpha = 0.28f * ga),
                                    Color.Transparent,
                                ),
                                center = center,
                                radius = size.minDimension * 0.85f,
                            ),
                        )
                        drawCircle(
                            color = Color.White.copy(alpha = 0.65f * (1f - rp * 0.65f) * ga),
                            radius = size.minDimension * (0.16f + 0.36f * rp),
                            center = center,
                            style = Stroke(width = 3.2f),
                        )
                    }
                    // Subtle perimeter LED diffuser channel
                    drawRoundRect(
                        color = accentColor.copy(alpha = 0.16f + 0.65f * ga),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(12f, 12f),
                        style = Stroke(width = 1.5f),
                    )
                }

                // Recessed LED status bar at top edge of pad
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 7.dp)
                        .size(width = 22.dp, height = 3.dp)
                        .clip(CircleShape)
                        .background(
                            if (isDepressed) Color.White else accentColor.copy(alpha = 0.62f),
                        ),
                )

                // Bold ✕ center marker when this pad was a mistake
                if (isError) {
                    Text(
                        text = "✕",
                        style = MaterialTheme.typography.headlineSmall,
                        color = Color.White,
                        fontWeight = FontWeight.ExtraBold,
                    )
                }

                // Subtle engraved pad number at bottom-right
                Text(
                    text = "0$padNumber",
                    style = MaterialTheme.typography.labelSmall.merge(TabularNumStyle),
                    color = if (isDepressed) Color.White else FocusColors.TextMuted.copy(alpha = 0.65f),
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 6.dp, bottom = 4.dp),
                )
            }
        }
    }
}
