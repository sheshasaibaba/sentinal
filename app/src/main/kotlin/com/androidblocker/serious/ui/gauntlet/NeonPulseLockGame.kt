package com.androidblocker.serious.ui.gauntlet

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.androidblocker.serious.ui.theme.FocusColors
import com.androidblocker.serious.ui.theme.StatusPill
import com.androidblocker.serious.ui.theme.TabularNumStyle
import java.security.SecureRandom
import kotlin.math.cos
import kotlin.math.sin

/**
 * Mini-Game 3: "Neon Pulse Lock"
 * Full-width machined mechanical vault dial with brushed-metal bezel, carbon center hub,
 * glowing Emerald lock window, plasma orb with comet trail, and a dedicated large bottom
 * trigger bar so your thumb NEVER blocks your view of the orbiting orb.
 */
@Composable
fun NeonPulseLockGame(
    onCompleted: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val totalLocks = 5
    val haptics = LocalHapticFeedback.current
    val rng = remember { SecureRandom() }
    val latestOnCompleted by rememberUpdatedState(onCompleted)

    var locksCompleted by remember { mutableIntStateOf(0) }
    val orbAngleState = remember { mutableFloatStateOf(0f) }
    var targetStartDeg by remember { mutableFloatStateOf(40f) }
    val directionState = remember { mutableFloatStateOf(1f) }
    val flashErrorFramesState = remember { mutableIntStateOf(0) }
    var isErrorFlash by remember { mutableStateOf(false) }

    val targetSweepDeg = (58f - locksCompleted * 6f).coerceAtLeast(30f)
    val speedDegPerSec = 155f + locksCompleted * 32f

    LaunchedEffect(locksCompleted) {
        var lastNanos = 0L
        while (true) {
            withFrameNanos { frameNanos ->
                if (lastNanos != 0L) {
                    val dt = ((frameNanos - lastNanos) / 1_000_000_000f).coerceAtMost(0.05f)
                    orbAngleState.floatValue =
                        ((orbAngleState.floatValue + directionState.floatValue * speedDegPerSec * dt) % 360f + 360f) % 360f
                    if (flashErrorFramesState.intValue > 0) {
                        flashErrorFramesState.intValue -= 1
                        if (flashErrorFramesState.intValue == 0) isErrorFlash = false
                    }
                }
                lastNanos = frameNanos
            }
        }
    }

    val handleTriggerTap: () -> Unit = {
        val normalizedOrb = ((orbAngleState.floatValue % 360f) + 360f) % 360f
        val normalizedStart = ((targetStartDeg % 360f) + 360f) % 360f
        val delta = ((normalizedOrb - normalizedStart) % 360f + 360f) % 360f
        if (delta <= targetSweepDeg) {
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            val nextLocks = locksCompleted + 1
            if (nextLocks >= totalLocks) {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                latestOnCompleted()
            } else {
                locksCompleted = nextLocks
                directionState.floatValue *= -1f
                targetStartDeg = (normalizedOrb + 90f + rng.nextInt(180)).mod(360f)
            }
        } else {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            flashErrorFramesState.intValue = 18
            isErrorFlash = true
            locksCompleted = 0
            targetStartDeg = rng.nextInt(360).toFloat()
        }
    }
    val latestTriggerTap by rememberUpdatedState(handleTriggerTap)

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (i in 1..totalLocks) {
                    val active = i <= locksCompleted
                    Box(
                        modifier = Modifier
                            .size(11.dp)
                            .clip(CircleShape)
                            .background(if (active) FocusColors.Emerald else FocusColors.SurfaceElevated)
                            .border(
                                1.dp,
                                if (active) Color.White.copy(alpha = 0.6f) else FocusColors.HairlineBorder,
                                CircleShape,
                            ),
                    )
                }
            }
            StatusPill(
                text = "Locks: $locksCompleted / $totalLocks",
                accentColor = if (isErrorFlash) FocusColors.Rose else FocusColors.Cyan,
            )
        }

        // Full-Width Recessed Hardware Vault Dial (unobstructed view)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(20.dp))
                .recessedHardwareTray(
                    cornerRadius = 20.dp,
                    showScrews = true,
                    accentBorder = if (isErrorFlash) FocusColors.Rose else FocusColors.HairlineBorder,
                )
                .pointerInput(Unit) {
                    detectTapGestures { latestTriggerTap() }
                }
                .padding(14.dp),
            contentAlignment = Alignment.Center,
        ) {
            // Full-size brushed steel outer bezel ring
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(CircleShape)
                    .materialSurface(
                        shape = CircleShape,
                        base = Color(0xFF282831),
                        material = SurfaceMaterial.BRUSHED_METAL,
                        seed = 77,
                        bevelIntensity = 1.2f,
                    )
                    .padding(12.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF0A0A0E)),
                contentAlignment = Alignment.Center,
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val pad = size.minDimension * 0.12f
                    val arcSize = Size(size.width - pad * 2, size.height - pad * 2)
                    val topLeft = Offset(pad, pad)
                    val radius = arcSize.width / 2f

                    // Precision machined dial tick marks around outer groove
                    val tickOuter = radius + pad * 0.65f
                    val tickInnerMinor = radius + pad * 0.36f
                    val tickInnerMajor = radius + pad * 0.22f
                    for (t in 0 until 36) {
                        val isMajor = t % 3 == 0
                        val a = Math.toRadians((t * 10 - 90).toDouble())
                        val cosA = cos(a).toFloat()
                        val sinA = sin(a).toFloat()
                        val inner = if (isMajor) tickInnerMajor else tickInnerMinor
                        drawLine(
                            color = if (isMajor) Color.White.copy(alpha = 0.28f) else Color.White.copy(alpha = 0.11f),
                            start = Offset(center.x + inner * cosA, center.y + inner * sinA),
                            end = Offset(center.x + tickOuter * cosA, center.y + tickOuter * sinA),
                            strokeWidth = if (isMajor) 2.4f else 1.2f,
                            cap = StrokeCap.Round,
                        )
                    }

                    // Recessed milled track channel
                    drawArc(
                        color = Color(0xFF1A1A22),
                        startAngle = 0f,
                        sweepAngle = 360f,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = 20f),
                    )
                    drawArc(
                        color = Color.White.copy(alpha = 0.06f),
                        startAngle = 0f,
                        sweepAngle = 360f,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = 2f),
                    )

                    // Multi-layer glowing Emerald target window
                    drawArc(
                        color = FocusColors.Emerald.copy(alpha = 0.28f),
                        startAngle = targetStartDeg - 90f,
                        sweepAngle = targetSweepDeg,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = 34f, cap = StrokeCap.Round),
                    )
                    drawArc(
                        color = FocusColors.Emerald,
                        startAngle = targetStartDeg - 90f,
                        sweepAngle = targetSweepDeg,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = 18f, cap = StrokeCap.Round),
                    )
                    drawArc(
                        color = Color.White.copy(alpha = 0.58f),
                        startAngle = targetStartDeg - 90f,
                        sweepAngle = targetSweepDeg,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = 5f, cap = StrokeCap.Round),
                    )

                    // Orbiting plasma orb + fading comet trail (read inside draw phase only)
                    val orbAngle = orbAngleState.floatValue
                    val dir = directionState.floatValue
                    val orbColor = if (flashErrorFramesState.intValue > 0) FocusColors.Rose else FocusColors.Cyan

                    for (step in 5 downTo 1) {
                        val trailAngle = Math.toRadians((orbAngle - dir * step * 6.5f - 90f).toDouble())
                        val tx = center.x + (radius * cos(trailAngle)).toFloat()
                        val ty = center.y + (radius * sin(trailAngle)).toFloat()
                        val frac = 1f - step / 6f
                        drawCircle(
                            color = orbColor.copy(alpha = 0.34f * frac),
                            radius = 13f * frac + 3f,
                            center = Offset(tx, ty),
                        )
                    }

                    val rad = Math.toRadians((orbAngle - 90f).toDouble())
                    val orbCenter = Offset(
                        x = center.x + (radius * cos(rad)).toFloat(),
                        y = center.y + (radius * sin(rad)).toFloat(),
                    )
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(orbColor.copy(alpha = 0.95f), orbColor.copy(alpha = 0.25f), Color.Transparent),
                            center = orbCenter,
                            radius = 40f,
                        ),
                        radius = 40f,
                        center = orbCenter,
                    )
                    drawCircle(color = Color.White, radius = 11f, center = orbCenter)
                }

                // Machined Carbon Inner Vault Hub
                Box(
                    modifier = Modifier
                        .size(134.dp)
                        .clip(CircleShape)
                        .materialSurface(
                            shape = CircleShape,
                            base = Color(0xFF1C1C23),
                            material = SurfaceMaterial.CARBON_WEAVE,
                            seed = 19,
                            bevelIntensity = 1.0f,
                        )
                        .border(
                            1.2.dp,
                            if (isErrorFlash) FocusColors.Rose.copy(alpha = 0.75f) else FocusColors.HairlineBorder,
                            CircleShape,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = "${locksCompleted}/$totalLocks",
                            style = MaterialTheme.typography.headlineMedium.merge(TabularNumStyle),
                            color = FocusColors.TextPrimary,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = if (isErrorFlash) "MISSED" else "LOCKED",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isErrorFlash) FocusColors.Rose else FocusColors.Emerald,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }

        // Dedicated Full-Width Thumb Trigger Bar BELOW the dial so your finger never obscures the orb
        val triggerShape = remember { RoundedCornerShape(14.dp) }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(68.dp)
                .clip(triggerShape)
                .materialSurface(
                    shape = triggerShape,
                    base = if (isErrorFlash) Color(0xFF4C1120) else Color(0xFF1B2434),
                    material = SurfaceMaterial.MATTE_RUBBER,
                    seed = 91,
                    glow = if (isErrorFlash) FocusColors.Rose else FocusColors.Emerald,
                    glowAlpha = 0.30f,
                )
                .border(
                    width = 1.5.dp,
                    color = if (isErrorFlash) FocusColors.Rose else FocusColors.Emerald.copy(alpha = 0.75f),
                    shape = triggerShape,
                )
                .pointerInput(Unit) {
                    detectTapGestures { latestTriggerTap() }
                },
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "TAP HERE TO LOCK PULSE",
                style = MaterialTheme.typography.titleMedium,
                color = Color.White,
                fontWeight = FontWeight.Bold,
            )
        }

        Text(
            text = "Tap the trigger bar (or dial) when the plasma orb crosses the glowing green arc. Missing resets the combo.",
            style = MaterialTheme.typography.bodySmall,
            color = FocusColors.TextSecondary,
        )
    }
}
