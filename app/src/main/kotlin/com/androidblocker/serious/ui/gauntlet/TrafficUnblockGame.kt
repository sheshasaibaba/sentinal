package com.androidblocker.serious.ui.gauntlet

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.androidblocker.serious.ui.theme.FocusColors
import com.androidblocker.serious.ui.theme.StatusPill
import com.androidblocker.serious.ui.theme.TabularNumStyle
import java.security.SecureRandom
import kotlin.math.roundToInt

/**
 * Rush Hour / Traffic Unblock engine adapted from Nikaalo (MIT License,
 * Copyright (c) 2026 coding-king-sk — https://github.com/coding-king-sk/nikaalo-game).
 * See project NOTICE for full license text.
 */
enum class BlockAxis { H, V }

data class UnblockPiece(
    val id: Int,
    val isHero: Boolean,
    val r: Int,
    val c: Int,
    val len: Int,
    val axis: BlockAxis,
) {
    fun cells(): List<Pair<Int, Int>> = (0 until len).map { i ->
        if (axis == BlockAxis.H) r to (c + i) else (r + i) to c
    }
}

class TrafficUnblockBoard(val size: Int = 6, val pieces: List<UnblockPiece>) {
    private val grid = Array(size) { IntArray(size) { EMPTY } }

    init {
        for (p in pieces) {
            for ((r, c) in p.cells()) {
                require(r in 0 until size && c in 0 until size) { "Piece ${p.id} out of bounds at $r,$c" }
                require(grid[r][c] == EMPTY) { "Overlapping piece ${p.id} at $r,$c" }
                grid[r][c] = p.id
            }
        }
    }

    val hero: UnblockPiece get() = pieces.first { it.isHero }

    /** Solved once the hero block reaches the right-edge exit gate. */
    val solved: Boolean get() = hero.let { it.axis == BlockAxis.H && it.c + it.len >= size }

    fun idAt(r: Int, c: Int): Int =
        if (r in 0 until size && c in 0 until size) grid[r][c] else WALL

    fun freeRange(piece: UnblockPiece): IntRange {
        var back = 0
        var forward = 0
        if (piece.axis == BlockAxis.H) {
            var c = piece.c - 1
            while (c >= 0 && grid[piece.r][c] == EMPTY) {
                back++
                c--
            }
            var cf = piece.c + piece.len
            while (cf < size && grid[piece.r][cf] == EMPTY) {
                forward++
                cf++
            }
        } else {
            var r = piece.r - 1
            while (r >= 0 && grid[r][piece.c] == EMPTY) {
                back++
                r--
            }
            var rf = piece.r + piece.len
            while (rf < size && grid[rf][piece.c] == EMPTY) {
                forward++
                rf++
            }
        }
        return -back..forward
    }

    fun move(id: Int, delta: Int): TrafficUnblockBoard {
        if (delta == 0) return this
        val piece = pieces.firstOrNull { it.id == id } ?: return this
        val clamped = delta.coerceIn(freeRange(piece))
        if (clamped == 0) return this
        val updated = pieces.map { p ->
            when {
                p.id != id -> p
                p.axis == BlockAxis.H -> p.copy(c = p.c + clamped)
                else -> p.copy(r = p.r + clamped)
            }
        }
        return TrafficUnblockBoard(size, updated)
    }

    companion object {
        const val EMPTY = -1
        const val WALL = -2

        /** BFS-verified 5–7 move 6×6 levels from MIT-licensed Nikaalo. */
        val VERIFIED_LEVELS: List<String> = listOf(
            "a302h,T343v,c132v,c332v,b353v,t102v,c522h",
            "a202h,T033h,T223v,b233v,t402v,c452v,c532h",
            "a102h,t022v,c542h,t312h,T043v,k202v,T053v",
            "a302h,k252v,b003h,b123v,c332v,b403h,t242v",
            "a312h,c542h,T413h,b043v,t012v,b253v,c232v,k512h,b303v,t342v",
            "a202h,t412h,T133v,k402v,k452v,c432h,k042v,t002v,c122v,t342h",
            "a002h,b253v,T323v,t302v,T223h,c042v,c432h,c212v,t102v,c032v",
            "a412h,t212v,k332v,k222h,c132h,T513h,t012h,k352v,T033h,b003v",
        )

        fun parseLevel(encoded: String): TrafficUnblockBoard {
            val pieces = encoded.split(",").mapIndexed { idx, token ->
                val t = token.trim()
                UnblockPiece(
                    id = idx,
                    isHero = t[0] == 'a',
                    r = t[1].digitToInt(),
                    c = t[2].digitToInt(),
                    len = t[3].digitToInt(),
                    axis = if (t[4] == 'h') BlockAxis.H else BlockAxis.V,
                )
            }
            return TrafficUnblockBoard(size = 6, pieces = pieces)
        }
    }
}

/**
 * Interactive 6×6 Traffic Unblock (Rush Hour) game:
 * Solves 3 distinct BFS-verified puzzles in a row to advance, with 1:1 GPU finger-tracking drag
 * along rails and procedural walnut/titanium/rose-anodized hardware textures.
 */
@Composable
fun TrafficUnblockGame(
    onSolved: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val totalPuzzles = 3
    val haptics = LocalHapticFeedback.current
    val latestOnSolved by rememberUpdatedState(onSolved)
    val levelSequence = remember {
        val rng = SecureRandom()
        TrafficUnblockBoard.VERIFIED_LEVELS
            .shuffled(java.util.Random(rng.nextLong()))
            .take(totalPuzzles)
    }
    var puzzleIndex by remember { mutableIntStateOf(0) }
    var board by remember {
        mutableStateOf(TrafficUnblockBoard.parseLevel(levelSequence[0]))
    }
    var moves by remember { mutableIntStateOf(0) }

    // Live drag state (read inside graphicsLayer{} so 120fps sliding never recomposes blocks)
    var draggingId by remember { mutableIntStateOf(-1) }
    val dragOffsetPx = remember { mutableFloatStateOf(0f) }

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
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                for (i in 0 until totalPuzzles) {
                    val color = when {
                        i < puzzleIndex -> FocusColors.Emerald
                        i == puzzleIndex -> FocusColors.Rose
                        else -> FocusColors.HairlineBorder
                    }
                    Box(
                        modifier = Modifier
                            .size(if (i == puzzleIndex) 10.dp else 8.dp)
                            .clip(CircleShape)
                            .background(color),
                    )
                }
                StatusPill(text = "Puzzle ${puzzleIndex + 1}/$totalPuzzles", accentColor = FocusColors.Rose)
                StatusPill(text = "Moves: $moves", accentColor = FocusColors.Cyan)
            }
            IconButton(
                onClick = {
                    board = TrafficUnblockBoard.parseLevel(levelSequence[puzzleIndex])
                    moves = 0
                    draggingId = -1
                    dragOffsetPx.floatValue = 0f
                },
            ) {
                Icon(Icons.Default.Refresh, contentDescription = "Reset board", tint = FocusColors.TextSecondary)
            }
        }

        // Recessed 6×6 Machined Hardware Board
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(18.dp))
                .recessedHardwareTray(cornerRadius = 18.dp, showScrews = true)
                .padding(14.dp),
        ) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        val gapPx = 4.dp.toPx()
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val boardW = size.width.toFloat()
                            if (boardW <= 0f) return@awaitEachGesture
                            val stepPx = (boardW + gapPx) / 6f

                            val col = (down.position.x / stepPx).toInt().coerceIn(0, 5)
                            val row = (down.position.y / stepPx).toInt().coerceIn(0, 5)
                            val hitId = board.idAt(row, col)
                            if (hitId < 0) return@awaitEachGesture

                            val piece = board.pieces.firstOrNull { it.id == hitId } ?: return@awaitEachGesture
                            val range = board.freeRange(piece)
                            if (range.first == 0 && range.last == 0) return@awaitEachGesture

                            down.consume()
                            draggingId = hitId
                            dragOffsetPx.floatValue = 0f
                            val startPos = down.position
                            val minPx = range.first * stepPx
                            val maxPx = range.last * stepPx
                            var lastSnapped = 0

                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) {
                                    change.consume()
                                    val deltaCells = (dragOffsetPx.floatValue / stepPx).roundToInt().coerceIn(range)
                                    draggingId = -1
                                    dragOffsetPx.floatValue = 0f
                                    if (deltaCells != 0) {
                                        val next = board.move(hitId, deltaCells)
                                        board = next
                                        moves += 1
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        if (next.solved) {
                                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                            if (puzzleIndex + 1 >= totalPuzzles) {
                                                latestOnSolved()
                                            } else {
                                                val nextIdx = puzzleIndex + 1
                                                puzzleIndex = nextIdx
                                                board = TrafficUnblockBoard.parseLevel(levelSequence[nextIdx])
                                                moves = 0
                                            }
                                        }
                                    }
                                    break
                                }
                                change.consume()
                                val raw = if (piece.axis == BlockAxis.H) {
                                    change.position.x - startPos.x
                                } else {
                                    change.position.y - startPos.y
                                }
                                val clamped = raw.coerceIn(minPx, maxPx)
                                dragOffsetPx.floatValue = clamped
                                val snapped = (clamped / stepPx).roundToInt()
                                if (snapped != lastSnapped) {
                                    lastSnapped = snapped
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                            }
                        }
                    },
            ) {
                val density = LocalDensity.current
                val gapPx = with(density) { 4.dp.toPx() }
                val totalPx = with(density) { maxWidth.toPx() }
                val cellPx = (totalPx - gapPx * 5f) / 6f
                val stepPx = cellPx + gapPx
                val cellDp = with(density) { cellPx.toDp() }
                val gapDp = 4.dp

                // Recessed 6×6 grid track slots
                for (r in 0 until 6) {
                    for (c in 0 until 6) {
                        val isExitSlot = r == board.hero.r && c == 5
                        Box(
                            modifier = Modifier
                                .offset {
                                    IntOffset((c * stepPx).roundToInt(), (r * stepPx).roundToInt())
                                }
                                .size(cellDp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (isExitSlot) FocusColors.Rose.copy(alpha = 0.14f) else Color(0xFF0A0A0D))
                                .border(
                                    1.dp,
                                    if (isExitSlot) FocusColors.Rose.copy(alpha = 0.55f) else Color.White.copy(alpha = 0.04f),
                                    RoundedCornerShape(6.dp),
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (isExitSlot) {
                                Text(
                                    text = "→",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = FocusColors.Rose,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                    }
                }

                // Sliding physical blocks
                val shape = remember { RoundedCornerShape(8.dp) }
                for (piece in board.pieces) {
                    key(piece.id) {
                        val wDp = if (piece.axis == BlockAxis.H) cellDp * piece.len + gapDp * (piece.len - 1) else cellDp
                        val hDp = if (piece.axis == BlockAxis.V) cellDp * piece.len + gapDp * (piece.len - 1) else cellDp
                        val isDragged = draggingId == piece.id

                        Box(
                            modifier = Modifier
                                .offset {
                                    IntOffset((piece.c * stepPx).roundToInt(), (piece.r * stepPx).roundToInt())
                                }
                                .graphicsLayer {
                                    if (isDragged) {
                                        translationX = if (piece.axis == BlockAxis.H) dragOffsetPx.floatValue else 0f
                                        translationY = if (piece.axis == BlockAxis.V) dragOffsetPx.floatValue else 0f
                                    } else {
                                        translationX = 0f
                                        translationY = 0f
                                    }
                                }
                                .size(width = wDp, height = hDp)
                                .clip(shape)
                                .materialSurface(
                                    shape = shape,
                                    base = when {
                                        piece.isHero -> Color(0xFF9F1239)
                                        piece.len >= 3 -> Color(0xFF282936)
                                        else -> Color(0xFF422C1D)
                                    },
                                    material = when {
                                        piece.isHero -> SurfaceMaterial.BRUSHED_METAL
                                        piece.len >= 3 -> SurfaceMaterial.CARBON_WEAVE
                                        else -> SurfaceMaterial.WALNUT_WOOD
                                    },
                                    seed = piece.id * 41,
                                    glow = if (piece.isHero) FocusColors.Rose else if (isDragged) FocusColors.Cyan else null,
                                    glowAlpha = if (piece.isHero) 0.42f else if (isDragged) 0.25f else 0f,
                                )
                                .border(
                                    width = if (piece.isHero || isDragged) 1.5.dp else 1.dp,
                                    color = when {
                                        isDragged -> FocusColors.Cyan
                                        piece.isHero -> FocusColors.Rose
                                        else -> FocusColors.HairlineBorder
                                    },
                                    shape = shape,
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (piece.isHero) {
                                Text(
                                    text = "KEY →",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                    }
                }
            }
        }

        Text(
            text = "Clear all 3 traffic puzzles by sliding blocks along their rails to free the glowing Rose KEY block.",
            style = MaterialTheme.typography.bodySmall,
            color = FocusColors.TextSecondary,
        )
    }
}
