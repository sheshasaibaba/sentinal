package com.androidblocker.serious.ui.gauntlet

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.androidblocker.serious.ui.theme.FocusColors
import com.androidblocker.serious.ui.theme.StatusPill
import com.androidblocker.serious.ui.theme.TabularNumStyle
import java.security.SecureRandom
import kotlin.math.abs
import kotlin.random.Random
import kotlin.random.asKotlinRandom

enum class SwipeDir { LEFT, RIGHT, UP, DOWN }

/**
 * 4×4 2048 merge engine inspired by MIT-licensed vlibrovs/2048
 * (Copyright (c) 2022 Vladyslav Librovskyi — see project NOTICE).
 */
object Tile2048Logic {
    const val TARGET_TILE = 128

    fun newBoard(random: Random = SecureRandom().asKotlinRandom()): List<Int> {
        val board = MutableList(16) { 0 }
        spawnTile(board, random)
        spawnTile(board, random)
        return board
    }

    fun slideLine(line: List<Int>): Pair<List<Int>, Int> {
        val nonZero = line.filter { it != 0 }
        val merged = ArrayList<Int>(4)
        var gained = 0
        var i = 0
        while (i < nonZero.size) {
            if (i + 1 < nonZero.size && nonZero[i] == nonZero[i + 1]) {
                val combined = nonZero[i] * 2
                merged.add(combined)
                gained += combined
                i += 2
            } else {
                merged.add(nonZero[i])
                i += 1
            }
        }
        while (merged.size < 4) merged.add(0)
        return merged to gained
    }

    fun move(
        board: List<Int>,
        dir: SwipeDir,
        random: Random = SecureRandom().asKotlinRandom(),
    ): Pair<List<Int>, Int> {
        val next = board.toMutableList()
        var totalGained = 0

        for (index in 0 until 4) {
            val coords = when (dir) {
                SwipeDir.LEFT -> List(4) { c -> index * 4 + c }
                SwipeDir.RIGHT -> List(4) { c -> index * 4 + (3 - c) }
                SwipeDir.UP -> List(4) { r -> r * 4 + index }
                SwipeDir.DOWN -> List(4) { r -> (3 - r) * 4 + index }
            }
            val line = coords.map { board[it] }
            val (slid, gained) = slideLine(line)
            totalGained += gained
            coords.forEachIndexed { pos, cellIdx -> next[cellIdx] = slid[pos] }
        }

        val changed = next != board
        if (changed) {
            spawnTile(next, random)
        }
        return next to totalGained
    }

    fun hasReachedTarget(board: List<Int>, target: Int = TARGET_TILE): Boolean =
        board.any { it >= target }

    fun hasMovesAvailable(board: List<Int>): Boolean {
        if (board.any { it == 0 }) return true
        for (r in 0 until 4) {
            for (c in 0 until 4) {
                val v = board[r * 4 + c]
                if (c < 3 && board[r * 4 + c + 1] == v) return true
                if (r < 3 && board[(r + 1) * 4 + c] == v) return true
            }
        }
        return false
    }

    private fun spawnTile(board: MutableList<Int>, random: Random) {
        val empties = board.indices.filter { board[it] == 0 }
        if (empties.isEmpty()) return
        val slot = empties[random.nextInt(empties.size)]
        board[slot] = if (random.nextInt(10) == 0) 4 else 2
    }
}

@Composable
fun Tile2048Game(
    onCompleted: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalHapticFeedback.current
    val latestOnCompleted by rememberUpdatedState(onCompleted)
    val rng = remember { SecureRandom().asKotlinRandom() }

    var board by remember { mutableStateOf(Tile2048Logic.newBoard(rng)) }
    var score by remember { mutableIntStateOf(0) }
    val maxTile = remember(board) { board.maxOrNull() ?: 0 }
    val stuck = remember(board) { !Tile2048Logic.hasMovesAvailable(board) }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                StatusPill(text = "Best: $maxTile / ${Tile2048Logic.TARGET_TILE}", accentColor = FocusColors.Amber)
                StatusPill(text = "Score: $score", accentColor = FocusColors.Cyan)
            }
            IconButton(
                onClick = {
                    board = Tile2048Logic.newBoard(rng)
                    score = 0
                },
            ) {
                Icon(Icons.Default.Refresh, contentDescription = "Restart 2048", tint = FocusColors.TextSecondary)
            }
        }

        // Recessed 4×4 Hardware Grid with Parent-Scroll-Safe Directional Swipe
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(18.dp))
                .recessedHardwareTray(cornerRadius = 18.dp, showScrews = true)
                .pointerInput(Unit) {
                    val thresholdPx = 28.dp.toPx()
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume()
                        val start = down.position
                        var swiped = false
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                change.consume()
                                break
                            }
                            change.consume()
                            if (!swiped) {
                                val dx = change.position.x - start.x
                                val dy = change.position.y - start.y
                                if (abs(dx) >= thresholdPx || abs(dy) >= thresholdPx) {
                                    swiped = true
                                    val dir = if (abs(dx) > abs(dy)) {
                                        if (dx > 0) SwipeDir.RIGHT else SwipeDir.LEFT
                                    } else {
                                        if (dy > 0) SwipeDir.DOWN else SwipeDir.UP
                                    }
                                    val (nextBoard, gained) = Tile2048Logic.move(board, dir, rng)
                                    if (nextBoard != board) {
                                        board = nextBoard
                                        score += gained
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        if (Tile2048Logic.hasReachedTarget(nextBoard)) {
                                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                            latestOnCompleted()
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                .padding(14.dp),
        ) {
            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (r in 0 until 4) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        for (c in 0 until 4) {
                            val value = board[r * 4 + c]
                            Tile2048Cell(
                                value = value,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxSize(),
                            )
                        }
                    }
                }
            }
        }

        Text(
            text = if (stuck) {
                "No moves left! Tap reset above to try again."
            } else {
                "Swipe in any direction to merge matching tiles until you forge a ${Tile2048Logic.TARGET_TILE} tile."
            },
            style = MaterialTheme.typography.bodySmall,
            color = if (stuck) FocusColors.Rose else FocusColors.TextSecondary,
        )
    }
}

@Composable
private fun Tile2048Cell(
    value: Int,
    modifier: Modifier = Modifier,
) {
    val shape = remember { RoundedCornerShape(10.dp) }
    if (value == 0) {
        Box(
            modifier = modifier
                .clip(shape)
                .background(Color(0xFF0A0A0D))
                .border(1.dp, Color.White.copy(alpha = 0.045f), shape),
        )
        return
    }

    val (base, accent, material) = when (value) {
        2 -> Triple(Color(0xFF272730), FocusColors.TextSecondary, SurfaceMaterial.SLATE_STONE)
        4 -> Triple(Color(0xFF3E2B1E), FocusColors.Amber, SurfaceMaterial.WALNUT_WOOD)
        8 -> Triple(Color(0xFF1E3A4C), FocusColors.Cyan, SurfaceMaterial.BRUSHED_METAL)
        16 -> Triple(Color(0xFF292556), FocusColors.Indigo, SurfaceMaterial.BRUSHED_METAL)
        32 -> Triple(Color(0xFF3F1D4F), FocusColors.Violet, SurfaceMaterial.CARBON_WEAVE)
        64 -> Triple(Color(0xFF5A162D), FocusColors.Rose, SurfaceMaterial.BRUSHED_METAL)
        else -> Triple(Color(0xFF124637), FocusColors.Emerald, SurfaceMaterial.BRUSHED_METAL)
    }

    Box(
        modifier = modifier
            .clip(shape)
            .materialSurface(
                shape = shape,
                base = base,
                material = material,
                seed = value * 17,
                glow = if (value >= 16) accent else null,
                glowAlpha = if (value >= 64) 0.45f else if (value >= 16) 0.22f else 0f,
            )
            .border(1.2.dp, accent.copy(alpha = 0.65f), shape),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = value.toString(),
            style = (if (value >= 100) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge)
                .merge(TabularNumStyle),
            color = if (value >= 8) Color.White else FocusColors.TextPrimary,
            fontWeight = FontWeight.Bold,
        )
    }
}
