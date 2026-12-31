package com.sentinel.app.ui.gauntlet

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalTextToolbar
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.sentinel.app.ui.theme.FocusColors
import com.sentinel.app.ui.theme.GradientButton
import com.sentinel.app.ui.theme.StatusPill
import com.sentinel.app.ui.theme.TabularNumStyle
import com.sentinel.app.util.DisabledTextToolbar
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.sin

private enum class LiquidPhase {
    HOLD_TO_CHARGE,
    CHARGED_CONFIRM_PHRASE,
}

private val FINAL_CONFIRM_PHRASES = listOf(
    "I am unlocking this on purpose, not by habit",
)

// ~25 seconds of continuous unbroken holding; lifting early immediately flushes at 0.90/sec.
// A 0.35s valve-pressurize warmup on each new touch makes rapid tap-spamming mathematically impossible.
private const val FILL_RATE_PER_SEC = 0.04f
private const val DRAIN_RATE_PER_SEC = 0.90f
private const val VALVE_WARMUP_SEC = 0.35f
private const val MIN_FLOOR_LEVEL = 0.02f

/**
 * Final Layer: "Liquid Neon Recharge"
 * Pressurized tall glass chamber with a machined overhead intake nozzle:
 * - Must be held CONTINUOUSLY for ~25 seconds while a glowing neon stream pours from the top nozzle.
 * - Releasing early immediately cuts the overhead stream and rapidly drains the chamber back to 0%.
 * - Zero tap-to-fill bypass: short taps cannot even open the intake valve before draining.
 * - Once 100% charged, locks the chamber and unlocks the exact confirmation phrase (paste disabled).
 */
@Composable
fun LiquidNeonRechargeStep(
    errorMessage: String?,
    onError: (String) -> Unit,
    onCompleted: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalHapticFeedback.current
    var phase by remember { mutableStateOf(LiquidPhase.HOLD_TO_CHARGE) }
    var isHolding by remember { mutableStateOf(false) }
    var isFlushing by remember { mutableStateOf(false) }
    var displayedPercent by remember { mutableIntStateOf(2) }
    var secondsLeft by remember { mutableIntStateOf(25) }
    var typedPhrase by remember { mutableStateOf("") }
    val activePhrase = remember { FINAL_CONFIRM_PHRASES.random() }

    // Draw-phase animated state (never read during composition)
    val fillLevelState = remember { mutableFloatStateOf(MIN_FLOOR_LEVEL) }
    val wavePhaseState = remember { mutableFloatStateOf(0f) }
    val breathPhaseState = remember { mutableFloatStateOf(0f) }
    val holdDurationState = remember { mutableFloatStateOf(0f) }
    val streamFlowState = remember { mutableFloatStateOf(0f) } // 0..1 smooth nozzle stream ramp
    val flushSpinState = remember { mutableFloatStateOf(0f) }
    val backWavePath = remember { Path() }
    val frontWavePath = remember { Path() }
    val crestLinePath = remember { Path() }
    val vortexPath = remember { Path() }

    // Stop the 60-120fps frame loop once the tank is 100% charged so typing uses zero animation CPU/GPU.
    LaunchedEffect(phase) {
        if (phase != LiquidPhase.HOLD_TO_CHARGE) {
            streamFlowState.floatValue = 0f
            isFlushing = false
            return@LaunchedEffect
        }
        var lastNanos = 0L
        while (phase == LiquidPhase.HOLD_TO_CHARGE) {
            withFrameNanos { now ->
                if (lastNanos != 0L) {
                    val dt = ((now - lastNanos) / 1_000_000_000f).coerceAtMost(0.05f)
                    wavePhaseState.floatValue =
                        (wavePhaseState.floatValue + dt * (if (isFlushing) 15f else if (isHolding) 6.5f else 3.6f)) % (2f * PI.toFloat())
                    breathPhaseState.floatValue =
                        (breathPhaseState.floatValue + dt * 1.4f) % (2f * PI.toFloat())
                    if (isFlushing) {
                        flushSpinState.floatValue =
                            (flushSpinState.floatValue + dt * 18f) % (2f * PI.toFloat())
                    }

                    if (phase == LiquidPhase.HOLD_TO_CHARGE) {
                        if (isHolding) {
                            holdDurationState.floatValue += dt
                            if (holdDurationState.floatValue >= VALVE_WARMUP_SEC) {
                                isFlushing = false
                                streamFlowState.floatValue = (streamFlowState.floatValue + dt * 6f).coerceAtMost(1f)
                                fillLevelState.floatValue = (fillLevelState.floatValue + dt * FILL_RATE_PER_SEC).coerceAtMost(1f)
                                if (fillLevelState.floatValue >= 1f) {
                                    isHolding = false
                                    isFlushing = false
                                    streamFlowState.floatValue = 0f
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    phase = LiquidPhase.CHARGED_CONFIRM_PHRASE
                                }
                            } else {
                                // Still pressurizing valve: ramp stream visual slightly without filling yet
                                streamFlowState.floatValue = (holdDurationState.floatValue / VALVE_WARMUP_SEC) * 0.4f
                            }
                        } else {
                            holdDurationState.floatValue = 0f
                            streamFlowState.floatValue = (streamFlowState.floatValue - dt * 10f).coerceAtLeast(0f)
                            if (fillLevelState.floatValue > MIN_FLOOR_LEVEL) {
                                isFlushing = true
                                fillLevelState.floatValue = (fillLevelState.floatValue - dt * DRAIN_RATE_PER_SEC)
                                    .coerceAtLeast(MIN_FLOOR_LEVEL)
                                if (fillLevelState.floatValue <= MIN_FLOOR_LEVEL) {
                                    isFlushing = false
                                }
                            } else {
                                isFlushing = false
                            }
                        }
                    } else {
                        streamFlowState.floatValue = 0f
                        isFlushing = false
                    }

                    val pct = (fillLevelState.floatValue * 100f).toInt().coerceIn(0, 100)
                    if (pct != displayedPercent) displayedPercent = pct
                    val rem = ceil(((1f - fillLevelState.floatValue) / FILL_RATE_PER_SEC).toDouble())
                        .toInt()
                        .coerceAtLeast(0)
                    if (rem != secondsLeft) secondsLeft = rem
                }
                lastNanos = now
            }
        }
    }

    val capShapeTop = remember { RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp) }
    val capShapeBottom = remember { RoundedCornerShape(bottomStart = 18.dp, bottomEnd = 18.dp) }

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
            StatusPill(
                text = when {
                    phase == LiquidPhase.CHARGED_CONFIRM_PHRASE -> "Core charged"
                    isFlushing -> "Draining"
                    isHolding -> "${secondsLeft}s left"
                    else -> "Hold for 25s"
                },
                accentColor = when {
                    isFlushing -> FocusColors.Rose
                    phase == LiquidPhase.CHARGED_CONFIRM_PHRASE -> FocusColors.Emerald
                    isHolding -> FocusColors.Cyan
                    else -> FocusColors.Amber
                },
            )
            Text(
                text = "$displayedPercent%",
                style = MaterialTheme.typography.titleMedium.merge(TabularNumStyle),
                color = FocusColors.TextPrimary,
                fontWeight = FontWeight.Bold,
            )
        }

        // Tall Pressurized Laboratory Glass Chamber with Overhead Intake Nozzle
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .border(
                    width = 1.5.dp,
                    color = when {
                        isFlushing -> FocusColors.Rose
                        phase == LiquidPhase.CHARGED_CONFIRM_PHRASE -> FocusColors.Emerald
                        isHolding -> FocusColors.Cyan.copy(alpha = 0.8f)
                        else -> FocusColors.HairlineBorder
                    },
                    shape = RoundedCornerShape(18.dp),
                ),
        ) {
            // Top brushed steel bulkhead cap
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(20.dp)
                    .materialSurface(
                        shape = capShapeTop,
                        base = Color(0xFF282832),
                        material = SurfaceMaterial.BRUSHED_METAL,
                        seed = 211,
                        bevelIntensity = 1.1f,
                    ),
            )

            // Interactive Tall Liquid Glass Tank (430.dp — larger visual volume, same 25s fill duration)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(430.dp)
                    .background(Color(0xFF07070A))
                    .pointerInput(phase) {
                        if (phase != LiquidPhase.HOLD_TO_CHARGE) return@pointerInput
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            down.consume()
                            isHolding = true
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            val pointerId = down.id
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == pointerId } ?: break
                                change.consume()
                                if (!change.pressed) break
                            }
                            if (isHolding) {
                                isHolding = false
                                if (fillLevelState.floatValue < 1f && fillLevelState.floatValue > MIN_FLOOR_LEVEL + 0.01f) {
                                    isFlushing = true
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                }
                            }
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val w = size.width
                    val h = size.height
                    val fillLevel = fillLevelState.floatValue
                    val wavePhase = wavePhaseState.floatValue
                    val breath = sin(breathPhaseState.floatValue) * 0.5f + 0.5f
                    val streamAlpha = streamFlowState.floatValue

                    val liquidTopColor = lerp(Color(0xFF06B6D4), Color(0xFFEC4899), breath)
                    val liquidBottomColor = lerp(Color(0xFF6366F1), Color(0xFF10B981), breath)

                    // Subtle chamber depth backdrop
                    drawRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                liquidTopColor.copy(alpha = 0.05f + 0.05f * breath),
                                liquidBottomColor.copy(alpha = 0.13f + 0.06f * breath),
                            ),
                        ),
                    )

                    val nozzleWidth = 34f
                    val nozzleHeight = 18f
                    val nozzleBottomY = nozzleHeight
                    val surfaceY = h * (1f - fillLevel)

                    // Overhead pressurized neon water stream pouring from the top nozzle into the tank
                    if (streamAlpha > 0.02f && surfaceY > nozzleBottomY) {
                        val streamBaseW = (10f + sin(wavePhase * 3f) * 2.2f) * streamAlpha
                        val cx = w / 2f

                        // Outer glowing stream aura
                        drawRect(
                            brush = Brush.horizontalGradient(
                                colors = listOf(
                                    Color.Transparent,
                                    liquidTopColor.copy(alpha = 0.45f * streamAlpha),
                                    Color.White.copy(alpha = 0.72f * streamAlpha),
                                    liquidTopColor.copy(alpha = 0.45f * streamAlpha),
                                    Color.Transparent,
                                ),
                                startX = cx - streamBaseW * 1.9f,
                                endX = cx + streamBaseW * 1.9f,
                            ),
                            topLeft = Offset(cx - streamBaseW * 1.9f, nozzleBottomY),
                            size = Size(streamBaseW * 3.8f, surfaceY - nozzleBottomY + 8f),
                        )

                        // Animated falling flow streaks inside the pouring water column
                        for (s in 0 until 5) {
                            val frac = ((wavePhase * 0.45f + s * 0.2f) % 1f)
                            val sy = nozzleBottomY + frac * (surfaceY - nozzleBottomY)
                            drawLine(
                                color = Color.White.copy(alpha = 0.65f * streamAlpha),
                                start = Offset(cx, sy),
                                end = Offset(cx, (sy + 26f).coerceAtMost(surfaceY)),
                                strokeWidth = 3.2f * streamAlpha,
                                cap = StrokeCap.Round,
                            )
                        }

                        // Impact splash glow + bouncing neon splash droplets at the water surface
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    Color.White.copy(alpha = 0.75f * streamAlpha),
                                    liquidTopColor.copy(alpha = 0.42f * streamAlpha),
                                    Color.Transparent,
                                ),
                                center = Offset(cx, surfaceY),
                                radius = 34f * streamAlpha,
                            ),
                            radius = 34f * streamAlpha,
                            center = Offset(cx, surfaceY),
                        )
                        for (d in 0 until 6) {
                            val t = ((wavePhase * 0.65f + d * 0.17f) % 1f)
                            val dir = if (d % 2 == 0) 1f else -1f
                            val spread = (14f + (d % 3) * 14f) * t * dir
                            val arcY = surfaceY - sin(t * PI.toFloat()) * (18f + (d % 3) * 8f)
                            drawCircle(
                                color = liquidTopColor.copy(alpha = (1f - t) * 0.9f * streamAlpha),
                                radius = (4.5f - t * 2f).coerceAtLeast(1.5f),
                                center = Offset(cx + spread, arcY),
                            )
                        }
                    }

                    // Machined overhead intake nozzle mounted under top bulkhead
                    drawRoundRect(
                        brush = Brush.horizontalGradient(
                            colors = listOf(Color(0xFF1A1A22), Color(0xFF3E3F4E), Color(0xFF1A1A22)),
                            startX = w / 2f - nozzleWidth / 2f,
                            endX = w / 2f + nozzleWidth / 2f,
                        ),
                        topLeft = Offset(w / 2f - nozzleWidth / 2f, -4f),
                        size = Size(nozzleWidth, nozzleHeight + 4f),
                        cornerRadius = CornerRadius(6f, 6f),
                    )
                    drawLine(
                        color = if (streamAlpha > 0.1f) liquidTopColor else FocusColors.HairlineBorder,
                        start = Offset(w / 2f - nozzleWidth * 0.35f, nozzleBottomY - 2f),
                        end = Offset(w / 2f + nozzleWidth * 0.35f, nozzleBottomY - 2f),
                        strokeWidth = 3f,
                        cap = StrokeCap.Round,
                    )

                    val amp = if (isFlushing) 16f else if (streamAlpha > 0.1f) 13f else 8f
                    val steps = 36
                    val cx = w / 2f
                    val drainY = h - 20f
                    val spin = flushSpinState.floatValue
                    // When flushing, depress the center of the liquid surface into a swirling funnel dip
                    val funnelDipMax = if (isFlushing) ((h - surfaceY) * 0.42f).coerceIn(18f, 96f) else 0f

                    // Back secondary wave
                    backWavePath.reset()
                    backWavePath.moveTo(0f, h)
                    backWavePath.lineTo(0f, surfaceY)
                    for (s in 0..steps) {
                        val frac = s / steps.toFloat()
                        val x = w * frac
                        val centerPull = 1f - kotlin.math.abs(frac - 0.5f) * 2f
                        val funnelDip = funnelDipMax * centerPull * centerPull * centerPull
                        val y = surfaceY + funnelDip + sin(frac * 2f * PI.toFloat() + wavePhase + 1.4f) * (amp * 0.7f)
                        backWavePath.lineTo(x, y)
                    }
                    backWavePath.lineTo(w, h)
                    backWavePath.close()
                    drawPath(
                        path = backWavePath,
                        brush = Brush.verticalGradient(
                            colors = listOf(liquidTopColor.copy(alpha = 0.42f), liquidBottomColor.copy(alpha = 0.55f)),
                            startY = surfaceY,
                            endY = h,
                        ),
                    )

                    // Front primary wave + glowing meniscus crest
                    frontWavePath.reset()
                    crestLinePath.reset()
                    frontWavePath.moveTo(0f, h)
                    for (s in 0..steps) {
                        val frac = s / steps.toFloat()
                        val x = w * frac
                        val centerPull = 1f - kotlin.math.abs(frac - 0.5f) * 2f
                        val funnelDip = funnelDipMax * centerPull * centerPull * centerPull
                        val y = surfaceY + funnelDip + sin(frac * 2.4f * PI.toFloat() - wavePhase) * amp
                        if (s == 0) {
                            frontWavePath.lineTo(x, y)
                            crestLinePath.moveTo(x, y)
                        } else {
                            frontWavePath.lineTo(x, y)
                            crestLinePath.lineTo(x, y)
                        }
                    }
                    frontWavePath.lineTo(w, h)
                    frontWavePath.close()
                    drawPath(
                        path = frontWavePath,
                        brush = Brush.verticalGradient(
                            colors = listOf(liquidTopColor.copy(alpha = 0.84f), liquidBottomColor.copy(alpha = 0.94f)),
                            startY = surfaceY,
                            endY = h,
                        ),
                    )
                    drawPath(
                        path = crestLinePath,
                        color = Color.White.copy(alpha = 0.55f),
                        style = Stroke(width = 2.6f, cap = StrokeCap.Round),
                    )

                    // Whirlpool / toilet-flush vortex animation pulling liquid into the bottom center drain
                    if (isFlushing && fillLevel > MIN_FLOOR_LEVEL) {
                        val vortexTopY = (surfaceY + funnelDipMax * 0.65f).coerceAtMost(drainY - 8f)
                        val vortexHeight = (drainY - vortexTopY).coerceAtLeast(12f)

                        // Central narrowing suction funnel column from surface dip down to center drain
                        vortexPath.reset()
                        val topHalfW = (w * 0.20f * fillLevel.coerceIn(0.25f, 1f)).coerceAtLeast(16f)
                        val botHalfW = 7f
                        vortexPath.moveTo(cx - topHalfW, vortexTopY)
                        vortexPath.quadraticTo(cx - botHalfW * 1.4f, vortexTopY + vortexHeight * 0.55f, cx - botHalfW, drainY)
                        vortexPath.lineTo(cx + botHalfW, drainY)
                        vortexPath.quadraticTo(cx + botHalfW * 1.4f, vortexTopY + vortexHeight * 0.55f, cx + topHalfW, vortexTopY)
                        vortexPath.close()
                        drawPath(
                            path = vortexPath,
                            brush = Brush.verticalGradient(
                                colors = listOf(
                                    Color.White.copy(alpha = 0.45f),
                                    Color(0xFF07070A).copy(alpha = 0.82f),
                                ),
                                startY = vortexTopY,
                                endY = drainY,
                            ),
                        )

                        // Spinning spiral vortex rings wrapping down the funnel into the center drain
                        for (ring in 0 until 6) {
                            val t = ((ring / 6f) + (spin / (2f * PI.toFloat()))) % 1f
                            val ry = vortexTopY + t * vortexHeight
                            val radiusX = (topHalfW * (1f - t * 0.78f)).coerceAtLeast(6f)
                            val radiusY = (radiusX * 0.30f).coerceAtLeast(3f)
                            drawOval(
                                color = Color.White.copy(alpha = (1f - t * 0.55f) * 0.55f),
                                topLeft = Offset(cx - radiusX, ry - radiusY),
                                size = Size(radiusX * 2f, radiusY * 2f),
                                style = Stroke(width = 2.4f),
                            )
                        }

                        // Swirling water particles pulled inward toward the bottom-center whirlpool drain
                        for (p in 0 until 12) {
                            val t = ((p / 12f) + (spin * 0.35f)) % 1f
                            val angle = spin * 1.6f + p * 1.05f
                            val r = (w * 0.38f) * (1f - t)
                            val px = cx + cos(angle) * r
                            val py = vortexTopY + t * vortexHeight
                            if (py >= surfaceY) {
                                drawCircle(
                                    color = Color.White.copy(alpha = (1f - t) * 0.72f),
                                    radius = (4.2f - t * 2.2f).coerceAtLeast(1.4f),
                                    center = Offset(px, py),
                                )
                            }
                        }

                        // Dark central drain aperture at the bottom center
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    Color(0xFF040407),
                                    liquidTopColor.copy(alpha = 0.65f),
                                    Color.Transparent,
                                ),
                                center = Offset(cx, drainY),
                                radius = 26f,
                            ),
                            radius = 26f,
                            center = Offset(cx, drainY),
                        )
                    }

                    // Rising micro-bubbles trapped inside the fluid volume
                    if (fillLevel > 0.10f) {
                        for (b in 0 until 10) {
                            val bx = w * (0.10f + b * 0.088f) + cos(wavePhase + b) * 6f
                            val travel = ((wavePhase * 0.14f + b * 0.23f) % 1f)
                            val by = h - travel * (h - surfaceY - 12f).coerceAtLeast(1f)
                            if (by > surfaceY + 10f) {
                                drawCircle(
                                    color = Color.White.copy(alpha = 0.28f * (1f - travel * 0.5f)),
                                    radius = 3.2f + (b % 3) * 1.4f,
                                    center = Offset(bx, by),
                                )
                            }
                        }
                    }

                    // Cylindrical glass specular reflection bands
                    drawRect(
                        brush = Brush.horizontalGradient(
                            colors = listOf(
                                Color.White.copy(alpha = 0.14f),
                                Color.White.copy(alpha = 0.03f),
                                Color.Transparent,
                            ),
                            startX = 0f,
                            endX = w * 0.22f,
                        ),
                    )
                    drawRect(
                        brush = Brush.horizontalGradient(
                            colors = listOf(
                                Color.Transparent,
                                Color.White.copy(alpha = 0.08f),
                                Color.Black.copy(alpha = 0.30f),
                            ),
                            startX = w * 0.80f,
                            endX = w,
                        ),
                    )

                    // Etched volumetric gauge ticks along right glass edge
                    for (t in 1..9) {
                        val y = h * (1f - t / 10f)
                        val isMajor = t % 2 == 0
                        val len = if (isMajor) 20f else 10f
                        drawLine(
                            color = Color.White.copy(alpha = if (isMajor) 0.34f else 0.16f),
                            start = Offset(w - len - 8f, y),
                            end = Offset(w - 8f, y),
                            strokeWidth = if (isMajor) 2f else 1.2f,
                            cap = StrokeCap.Round,
                        )
                    }
                }

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(16.dp),
                ) {
                    Text(
                        text = when {
                            phase == LiquidPhase.CHARGED_CONFIRM_PHRASE -> "Core charged"
                            isFlushing -> "Draining"
                            isHolding -> "${secondsLeft}s left"
                            else -> "Hold to charge"
                        },
                        style = MaterialTheme.typography.titleLarge.merge(TabularNumStyle),
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                    )
                    val subline = when {
                        phase == LiquidPhase.CHARGED_CONFIRM_PHRASE -> "Sign off below to break the seal"
                        isFlushing -> "Hold without lifting to fill it back up"
                        isHolding -> "Keep holding"
                        else -> "Hold for 25 seconds without letting go"
                    }
                    Text(
                        text = subline,
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.86f),
                        textAlign = TextAlign.Center,
                    )
                }
            }

            // Bottom brushed steel bulkhead cap
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(20.dp)
                    .materialSurface(
                        shape = capShapeBottom,
                        base = Color(0xFF282832),
                        material = SurfaceMaterial.BRUSHED_METAL,
                        seed = 229,
                        bevelIntensity = 1.1f,
                    ),
            )
        }

        if (phase == LiquidPhase.CHARGED_CONFIRM_PHRASE) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(FocusColors.SurfaceElevated)
                    .border(1.dp, FocusColors.Emerald.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                    .padding(14.dp),
            ) {
                Text(
                    text = activePhrase,
                    style = MaterialTheme.typography.bodyMedium,
                    color = FocusColors.TextPrimary,
                    fontWeight = FontWeight.SemiBold,
                )
            }

            CompositionLocalProvider(LocalTextToolbar provides DisabledTextToolbar) {
                OutlinedTextField(
                    value = typedPhrase,
                    onValueChange = { next ->
                        val isAutoSpacePunctuation = next.length == typedPhrase.length + 2 &&
                            next.startsWith(typedPhrase) &&
                            next.endsWith(" ")
                        if (isSingleCharManualEdit(typedPhrase, next) || isAutoSpacePunctuation) {
                            typedPhrase = next
                        } else {
                            onError("Paste is disabled. Type it manually.")
                        }
                    },
                    label = { Text("Type the line above to sign off", color = FocusColors.TextSecondary) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        autoCorrectEnabled = false,
                        imeAction = ImeAction.Done,
                    ),
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = FocusColors.Indigo,
                        unfocusedBorderColor = FocusColors.HairlineBorder,
                        focusedTextColor = FocusColors.TextPrimary,
                        unfocusedTextColor = FocusColors.TextPrimary,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            if (errorMessage != null) {
                Text(text = errorMessage, color = FocusColors.Rose, style = MaterialTheme.typography.bodySmall)
            }

            GradientButton(
                onClick = {
                    fun cleanPhrase(s: String) = s
                        .replace(Regex("[^a-zA-Z0-9\\s]"), "")
                        .trim()
                        .replace(Regex("\\s+"), " ")
                    if (cleanPhrase(typedPhrase).equals(cleanPhrase(activePhrase), ignoreCase = true)) {
                        onCompleted()
                    } else {
                        onError("Type the line as shown above.")
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Break the seal and unlock", fontWeight = FontWeight.SemiBold)
            }
        }
    }
}
