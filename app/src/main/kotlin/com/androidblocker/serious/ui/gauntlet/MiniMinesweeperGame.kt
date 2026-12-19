package com.androidblocker.serious.ui.gauntlet

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.androidblocker.serious.ui.theme.FocusColors
import com.androidblocker.serious.ui.theme.StatusPill
import com.androidblocker.serious.ui.theme.TabularNumStyle
import kotlinx.coroutines.delay
import java.security.SecureRandom
import kotlin.random.Random
import kotlin.random.asKotlinRandom

data class MineCell(
    val index: Int,
    val hasMine: Boolean = false,
    val adjacentMines: Int = 0,
    val revealed: Boolean = false,
    val flagged: Boolean = false,
)

data class MiniMinesweeperState(
    val size: Int = 5,
    val mineCount: Int = 5,
    val cells: List<MineCell> = List(25) { MineCell(index = it) },
    val initialized: Boolean = false,
    val hitMine: Boolean = false,
) {
    val safeCellsTotal: Int get() = size * size - mineCount
    val safeCellsRevealed: Int get() = cells.count { it.revealed && !it.hasMine }
    val flagsUsed: Int get() = cells.count { it.flagged }
    val isCleared: Boolean get() = initialized && !hitMine && safeCellsRevealed >= safeCellsTotal
}

/**
 * 5×5 safe-first-tap Minesweeper engine inspired by Apache-2.0 jayasuryat/minesweeper-j-compose
 * (see project NOTICE).
 */
object MiniMinesweeperLogic {

    fun neighbors(index: Int, size: Int = 5): List<Int> {
        val r = index / size
        val c = index % size
        val out = ArrayList<Int>(8)
        for (dr in -1..1) {
            for (dc in -1..1) {
                if (dr == 0 && dc == 0) continue
                val nr = r + dr
                val nc = c + dc
                if (nr in 0 until size && nc in 0 until size) {
                    out.add(nr * size + nc)
                }
            }
        }
        return out
    }

    fun generateAfterFirstTap(
        firstTapIndex: Int,
        size: Int = 5,
        mineCount: Int = 5,
        random: Random = SecureRandom().asKotlinRandom(),
    ): MiniMinesweeperState {
        val total = size * size
        val candidates = (0 until total).filter { it != firstTapIndex }.shuffled(random)
        val mineIndices = candidates.take(mineCount).toSet()
        val cells = List(total) { idx ->
            val adj = neighbors(idx, size).count { it in mineIndices }
            MineCell(index = idx, hasMine = idx in mineIndices, adjacentMines = adj)
        }
        val initialized = MiniMinesweeperState(
            size = size,
            mineCount = mineCount,
            cells = cells,
            initialized = true,
            hitMine = false,
        )
        return reveal(initialized, firstTapIndex, random)
    }

    fun reveal(
        state: MiniMinesweeperState,
        index: Int,
        random: Random = SecureRandom().asKotlinRandom(),
    ): MiniMinesweeperState {
        if (!state.initialized) {
            return generateAfterFirstTap(index, state.size, state.mineCount, random)
        }
        val target = state.cells.getOrNull(index) ?: return state
        if (target.revealed || target.flagged || state.hitMine) return state

        val nextCells = state.cells.toMutableList()
        if (target.hasMine) {
            // Reveal all mines on detonation
            for (i in nextCells.indices) {
                if (nextCells[i].hasMine) nextCells[i] = nextCells[i].copy(revealed = true)
            }
            return state.copy(cells = nextCells, hitMine = true)
        }

        // BFS flood-fill reveal for zero-adjacent cells
        val queue = ArrayDeque<Int>()
        queue.add(index)
        val visited = HashSet<Int>()
        while (queue.isNotEmpty()) {
            val cur = queue.removeFirst()
            if (!visited.add(cur)) continue
            val cell = nextCells[cur]
            if (cell.flagged || cell.hasMine) continue
            nextCells[cur] = cell.copy(revealed = true)
            if (cell.adjacentMines == 0) {
                for (n in neighbors(cur, state.size)) {
                    if (n !in visited && !nextCells[n].revealed && !nextCells[n].flagged) {
                        queue.add(n)
                    }
                }
            }
        }
        return state.copy(cells = nextCells)
    }

    fun toggleFlag(state: MiniMinesweeperState, index: Int): MiniMinesweeperState {
        val target = state.cells.getOrNull(index) ?: return state
        if (target.revealed || state.hitMine) return state
        val next = state.cells.toMutableList()
        next[index] = target.copy(flagged = !target.flagged)
        return state.copy(cells = next)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MiniMinesweeperGame(
    onCompleted: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalHapticFeedback.current
    val latestOnCompleted by rememberUpdatedState(onCompleted)
    val rng = remember { SecureRandom().asKotlinRandom() }

    var state by remember { mutableStateOf(MiniMinesweeperState()) }
    var flagMode by remember { mutableStateOf(false) }

    // Auto-reset cleanly after a brief detonation flash if user hits a mine
    LaunchedEffect(state.hitMine) {
        if (state.hitMine) {
            delay(850L)
            state = MiniMinesweeperState()
        }
    }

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
                StatusPill(
                    text = "Safe: ${state.safeCellsRevealed}/${state.safeCellsTotal}",
                    accentColor = if (state.hitMine) FocusColors.Rose else FocusColors.Emerald,
                )
                StatusPill(
                    text = "Mines: ${state.mineCount - state.flagsUsed}",
                    accentColor = FocusColors.Amber,
                )
            }

            // Flag mode toggle chip
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (flagMode) FocusColors.Amber.copy(alpha = 0.25f) else FocusColors.SurfaceElevated)
                    .border(
                        1.dp,
                        if (flagMode) FocusColors.Amber else FocusColors.HairlineBorder,
                        RoundedCornerShape(10.dp),
                    )
                    .combinedClickable(onClick = { flagMode = !flagMode })
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Flag,
                        contentDescription = "Toggle flag mode",
                        tint = if (flagMode) FocusColors.Amber else FocusColors.TextSecondary,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = if (flagMode) "Flag ON" else "Flag",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (flagMode) FocusColors.Amber else FocusColors.TextSecondary,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }

        // Recessed 5×5 Brushed-Metal Minesweeper Deck
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(18.dp))
                .recessedHardwareTray(cornerRadius = 18.dp, showScrews = true)
                .padding(14.dp),
        ) {
            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                for (r in 0 until state.size) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        for (c in 0 until state.size) {
                            val idx = r * state.size + c
                            val cell = state.cells[idx]
                            val shape = remember { RoundedCornerShape(8.dp) }

                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxSize()
                                    .clip(shape)
                                    .then(
                                        if (cell.revealed) {
                                            Modifier
                                                .background(
                                                    if (cell.hasMine) FocusColors.Rose.copy(alpha = 0.28f) else Color(0xFF0C0C10),
                                                )
                                                .border(
                                                    1.dp,
                                                    if (cell.hasMine) FocusColors.Rose else Color.White.copy(alpha = 0.06f),
                                                    shape,
                                                )
                                        } else {
                                            Modifier
                                                .materialSurface(
                                                    shape = shape,
                                                    base = Color(0xFF292A33),
                                                    material = SurfaceMaterial.BRUSHED_METAL,
                                                    seed = idx * 19,
                                                )
                                                .border(
                                                    1.dp,
                                                    if (cell.flagged) FocusColors.Amber else FocusColors.HairlineBorder,
                                                    shape,
                                                )
                                        },
                                    )
                                    .combinedClickable(
                                        onClick = {
                                            val next = if (flagMode) {
                                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                MiniMinesweeperLogic.toggleFlag(state, idx)
                                            } else {
                                                val updated = MiniMinesweeperLogic.reveal(state, idx, rng)
                                                if (updated.hitMine) {
                                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                                } else {
                                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                }
                                                updated
                                            }
                                            state = next
                                            if (next.isCleared) {
                                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                                latestOnCompleted()
                                            }
                                        },
                                        onLongClick = {
                                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                            state = MiniMinesweeperLogic.toggleFlag(state, idx)
                                        },
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                when {
                                    cell.revealed && cell.hasMine -> Text(
                                        text = "✕",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = FocusColors.Rose,
                                        fontWeight = FontWeight.Bold,
                                    )
                                    cell.revealed && cell.adjacentMines > 0 -> Text(
                                        text = cell.adjacentMines.toString(),
                                        style = MaterialTheme.typography.titleMedium.merge(TabularNumStyle),
                                        color = when (cell.adjacentMines) {
                                            1 -> FocusColors.Cyan
                                            2 -> FocusColors.Emerald
                                            3 -> FocusColors.Amber
                                            else -> FocusColors.Rose
                                        },
                                        fontWeight = FontWeight.Bold,
                                    )
                                    !cell.revealed && cell.flagged -> Icon(
                                        imageVector = Icons.Default.Flag,
                                        contentDescription = "Flagged",
                                        tint = FocusColors.Amber,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        Text(
            text = if (state.hitMine) {
                "Mine detonated! Resetting board…"
            } else {
                "Clear all ${state.safeCellsTotal} safe tiles without hitting a mine. Long-press (or toggle Flag) to mark mines."
            },
            style = MaterialTheme.typography.bodySmall,
            color = if (state.hitMine) FocusColors.Rose else FocusColors.TextSecondary,
        )
    }
}
