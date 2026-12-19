package com.androidblocker.serious.ui.gauntlet

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.androidblocker.serious.ui.theme.FocusColors
import com.androidblocker.serious.ui.theme.StatusPill
import com.androidblocker.serious.ui.theme.TabularNumStyle
import java.security.SecureRandom
import kotlin.random.Random
import kotlin.random.asKotlinRandom

object SchulteGridLogic {
    const val GRID_SIZE = 5
    const val TOTAL_NUMBERS = 25

    fun generateBoard(random: Random = SecureRandom().asKotlinRandom()): List<Int> =
        (1..TOTAL_NUMBERS).shuffled(random)
}

/**
 * Easy Tier Cognitive Focus Game: "Schulte Focus Grid (5×5)"
 * Tap numbers 1 → 25 in strict ascending order on a shuffled 5×5 brushed-metal grid.
 * Trains visual scanning and pulls the brain completely out of impulsive autopilot.
 */
@Composable
fun SchulteGridGame(
    onCompleted: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalHapticFeedback.current
    val latestOnCompleted by rememberUpdatedState(onCompleted)
    val board = remember { SchulteGridLogic.generateBoard() }
    var nextExpected by remember { mutableIntStateOf(1) }
    var wrongTapValue by remember { mutableIntStateOf(-1) }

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
            StatusPill(
                text = "Find: $nextExpected / ${SchulteGridLogic.TOTAL_NUMBERS}",
                accentColor = if (wrongTapValue > 0) FocusColors.Rose else FocusColors.Cyan,
            )
            StatusPill(
                text = "Cleared: ${nextExpected - 1}",
                accentColor = FocusColors.Emerald,
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(18.dp))
                .recessedHardwareTray(
                    cornerRadius = 18.dp,
                    showScrews = true,
                    accentBorder = if (wrongTapValue > 0) FocusColors.Rose else FocusColors.HairlineBorder,
                )
                .padding(14.dp),
        ) {
            val tileShape = remember { RoundedCornerShape(8.dp) }
            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                for (r in 0 until SchulteGridLogic.GRID_SIZE) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        for (c in 0 until SchulteGridLogic.GRID_SIZE) {
                            val value = board[r * SchulteGridLogic.GRID_SIZE + c]
                            val isCleared = value < nextExpected
                            val isWrong = value == wrongTapValue

                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxSize()
                                    .clip(tileShape)
                                    .then(
                                        if (isCleared) {
                                            Modifier
                                                .background(FocusColors.Emerald.copy(alpha = 0.14f))
                                                .border(1.dp, FocusColors.Emerald.copy(alpha = 0.45f), tileShape)
                                        } else {
                                            Modifier
                                                .materialSurface(
                                                    shape = tileShape,
                                                    base = if (isWrong) Color(0xFF4C1120) else Color(0xFF282932),
                                                    material = if (value % 2 == 0) SurfaceMaterial.BRUSHED_METAL else SurfaceMaterial.SLATE_STONE,
                                                    seed = value * 23,
                                                    glow = if (isWrong) FocusColors.Rose else null,
                                                    glowAlpha = if (isWrong) 0.45f else 0f,
                                                )
                                                .border(
                                                    1.dp,
                                                    if (isWrong) FocusColors.Rose else FocusColors.HairlineBorder,
                                                    tileShape,
                                                )
                                        },
                                    )
                                    .clickable(enabled = !isCleared) {
                                        if (value == nextExpected) {
                                            wrongTapValue = -1
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            if (nextExpected >= SchulteGridLogic.TOTAL_NUMBERS) {
                                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                                latestOnCompleted()
                                            } else {
                                                nextExpected += 1
                                            }
                                        } else {
                                            wrongTapValue = value
                                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        }
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = value.toString(),
                                    style = MaterialTheme.typography.titleMedium.merge(TabularNumStyle),
                                    color = when {
                                        isCleared -> FocusColors.Emerald.copy(alpha = 0.7f)
                                        isWrong -> Color.White
                                        else -> FocusColors.TextPrimary
                                    },
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                    }
                }
            }
        }

        Text(
            text = "Scan the grid and tap numbers 1 through 25 in exact order.",
            style = MaterialTheme.typography.bodySmall,
            color = FocusColors.TextSecondary,
        )
    }
}
