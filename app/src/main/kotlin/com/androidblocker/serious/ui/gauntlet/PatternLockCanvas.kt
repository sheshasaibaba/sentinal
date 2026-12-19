package com.androidblocker.serious.ui.gauntlet

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import com.androidblocker.serious.ui.theme.FocusColors
import kotlin.math.hypot

/**
 * Custom Compose Canvas 3x3 Pattern Lock set into a recessed machined hardware tray.
 * Uses [awaitEachGesture] and consumes pointer events immediately so tracing vertically
 * never fights a parent verticalScroll container.
 * Nodes are indexed 0..8 left-to-right, top-to-bottom.
 */
@Composable
fun PatternLockCanvas(
    modifier: Modifier = Modifier,
    isError: Boolean = false,
    resetTrigger: Int = 0,
    onPatternCompleted: (List<Int>) -> Unit,
) {
    val selectedNodes = remember { mutableStateListOf<Int>() }
    var currentPointer by remember { mutableStateOf<Offset?>(null) }
    val latestOnPatternCompleted by rememberUpdatedState(onPatternCompleted)
    val haptics = LocalHapticFeedback.current

    LaunchedEffect(resetTrigger) {
        selectedNodes.clear()
        currentPointer = null
    }

    val lineColor = if (isError) FocusColors.Rose else FocusColors.Indigo
    val glowColor = if (isError) FocusColors.Rose.copy(alpha = 0.28f) else FocusColors.Violet.copy(alpha = 0.34f)

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .clip(RoundedCornerShape(18.dp))
            .recessedHardwareTray(
                cornerRadius = 18.dp,
                showScrews = true,
                accentBorder = if (isError) FocusColors.Rose.copy(alpha = 0.55f) else FocusColors.HairlineBorder,
            )
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    val centers = patternCenters(size.width.toFloat())
                    val hitRadius = size.width * HIT_RADIUS_FRACTION
                    selectedNodes.clear()
                    currentPointer = down.position
                    findHitNode(down.position, centers, hitRadius)?.let {
                        selectedNodes.add(it)
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }

                    val pointerId = down.id
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == pointerId } ?: break
                        if (!change.pressed) {
                            change.consume()
                            currentPointer = null
                            if (selectedNodes.isNotEmpty()) {
                                latestOnPatternCompleted(selectedNodes.toList())
                            }
                            break
                        }
                        change.consume()
                        val pos = change.position
                        currentPointer = pos
                        val hit = findHitNode(pos, centers, hitRadius)
                        if (hit != null && hit !in selectedNodes) {
                            val prev = selectedNodes.lastOrNull()
                            if (prev != null) {
                                midpointNode(prev, hit)?.let { mid ->
                                    if (mid !in selectedNodes) selectedNodes.add(mid)
                                }
                            }
                            selectedNodes.add(hit)
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                    }
                }
            },
    ) {
        val centers = patternCenters(size.width)
        val socketRadius = size.width * 0.064f
        val nodeRadius = size.width * 0.044f
        val glowRadius = size.width * 0.088f
        val lineWidth = size.width * 0.026f

        // Draw glowing trace lines between selected nodes
        for (i in 0 until selectedNodes.size - 1) {
            val from = centers[selectedNodes[i]]
            val to = centers[selectedNodes[i + 1]]
            drawLine(color = glowColor, start = from, end = to, strokeWidth = lineWidth * 2.8f, cap = StrokeCap.Round)
            drawLine(color = lineColor, start = from, end = to, strokeWidth = lineWidth, cap = StrokeCap.Round)
            drawLine(color = Color.White.copy(alpha = 0.45f), start = from, end = to, strokeWidth = lineWidth * 0.3f, cap = StrokeCap.Round)
        }

        // Draw active drag line to finger
        val lastSelected = selectedNodes.lastOrNull()
        val pointer = currentPointer
        if (lastSelected != null && pointer != null) {
            drawLine(
                color = lineColor.copy(alpha = 0.65f),
                start = centers[lastSelected],
                end = pointer,
                strokeWidth = lineWidth * 0.72f,
                cap = StrokeCap.Round,
            )
        }

        // Draw 9 recessed machined grid sockets & glowing pins
        centers.forEachIndexed { index, center ->
            // Outer recessed metallic socket bevel
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color(0xFF060608), Color(0xFF1A1A22)),
                    center = center,
                    radius = socketRadius,
                ),
                radius = socketRadius,
                center = center,
            )
            drawCircle(
                color = Color.White.copy(alpha = 0.12f),
                radius = socketRadius,
                center = center,
                style = Stroke(width = 1.5f),
            )

            if (index in selectedNodes) {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(lineColor.copy(alpha = 0.75f), glowColor, Color.Transparent),
                        center = center,
                        radius = glowRadius,
                    ),
                    radius = glowRadius,
                    center = center,
                )
                drawCircle(color = lineColor, radius = nodeRadius * 0.68f, center = center)
                drawCircle(color = Color.White, radius = nodeRadius * 0.28f, center = center)
            } else {
                drawCircle(color = FocusColors.SurfaceElevated, radius = nodeRadius * 0.85f, center = center)
                drawCircle(
                    color = FocusColors.HairlineBorder,
                    radius = nodeRadius * 0.85f,
                    center = center,
                    style = Stroke(width = size.width * 0.008f),
                )
                drawCircle(color = FocusColors.TextMuted, radius = nodeRadius * 0.26f, center = center)
            }
        }
    }
}

private const val HIT_RADIUS_FRACTION = 0.155f

private fun patternCenters(width: Float): List<Offset> {
    val padding = width * 0.18f
    val step = (width - padding * 2f) / 2f
    return List(9) { index -> Offset(padding + (index % 3) * step, padding + (index / 3) * step) }
}

private fun findHitNode(point: Offset, centers: List<Offset>, hitRadius: Float): Int? {
    centers.forEachIndexed { index, center ->
        if (hypot(point.x - center.x, point.y - center.y) <= hitRadius) {
            return index
        }
    }
    return null
}

private fun midpointNode(a: Int, b: Int): Int? {
    val rowA = a / 3
    val colA = a % 3
    val rowB = b / 3
    val colB = b % 3
    return if ((rowA + rowB) % 2 == 0 && (colA + colB) % 2 == 0) {
        val midRow = (rowA + rowB) / 2
        val midCol = (colA + colB) / 2
        val mid = midRow * 3 + midCol
        if (mid != a && mid != b) mid else null
    } else {
        null
    }
}
