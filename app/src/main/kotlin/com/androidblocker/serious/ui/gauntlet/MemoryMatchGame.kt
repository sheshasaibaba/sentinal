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
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.unit.sp
import com.androidblocker.serious.ui.theme.FocusColors
import com.androidblocker.serious.ui.theme.StatusPill
import kotlinx.coroutines.delay
import java.security.SecureRandom
import kotlin.random.Random
import kotlin.random.asKotlinRandom

data class MemorySymbol(val id: Int, val glyph: String, val accent: Color)

object MemoryMatchLogic {
    val SYMBOLS: List<MemorySymbol> = listOf(
        MemorySymbol(0, "◆", Color(0xFF06B6D4)),
        MemorySymbol(1, "▲", Color(0xFF10B981)),
        MemorySymbol(2, "★", Color(0xFFF59E0B)),
        MemorySymbol(3, "●", Color(0xFF8B5CF6)),
        MemorySymbol(4, "✦", Color(0xFFF43F5E)),
        MemorySymbol(5, "❖", Color(0xFF6366F1)),
        MemorySymbol(6, "⬢", Color(0xFF84CC16)),
        MemorySymbol(7, "☀", Color(0xFFF97316)),
    )

    fun generateDeck(random: Random = SecureRandom().asKotlinRandom()): List<MemorySymbol> =
        (SYMBOLS + SYMBOLS).shuffled(random)
}

/**
 * Easy Tier Cognitive Game: "Memory Card Match (4×4)"
 * Flip 16 carbon-weave tiles to pair all 8 glowing geometric symbols.
 */
@Composable
fun MemoryMatchGame(
    onCompleted: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalHapticFeedback.current
    val latestOnCompleted by rememberUpdatedState(onCompleted)
    val deck = remember { MemoryMatchLogic.generateDeck() }

    var matchedIds by remember { mutableStateOf<Set<Int>>(emptySet()) }
    var firstFlipped by remember { mutableIntStateOf(-1) }
    var secondFlipped by remember { mutableIntStateOf(-1) }
    var flips by remember { mutableIntStateOf(0) }

    val resolvingMismatch = firstFlipped >= 0 && secondFlipped >= 0

    LaunchedEffect(firstFlipped, secondFlipped) {
        if (firstFlipped >= 0 && secondFlipped >= 0) {
            delay(650L)
            firstFlipped = -1
            secondFlipped = -1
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
            StatusPill(
                text = "Pairs: ${matchedIds.size} / ${MemoryMatchLogic.SYMBOLS.size}",
                accentColor = FocusColors.Emerald,
            )
            StatusPill(text = "Flips: $flips", accentColor = FocusColors.Cyan)
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(18.dp))
                .recessedHardwareTray(cornerRadius = 18.dp, showScrews = true)
                .padding(14.dp),
        ) {
            val shape = remember { RoundedCornerShape(10.dp) }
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
                            val idx = r * 4 + c
                            val symbol = deck[idx]
                            val isMatched = symbol.id in matchedIds
                            val isFaceUp = isMatched || idx == firstFlipped || idx == secondFlipped

                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxSize()
                                    .clip(shape)
                                    .then(
                                        if (isFaceUp) {
                                            Modifier
                                                .background(symbol.accent.copy(alpha = if (isMatched) 0.22f else 0.16f))
                                                .border(
                                                    width = if (isMatched) 1.5.dp else 1.2.dp,
                                                    color = symbol.accent.copy(alpha = if (isMatched) 0.9f else 0.7f),
                                                    shape = shape,
                                                )
                                        } else {
                                            Modifier
                                                .materialSurface(
                                                    shape = shape,
                                                    base = Color(0xFF24252E),
                                                    material = SurfaceMaterial.CARBON_WEAVE,
                                                    seed = idx * 31,
                                                )
                                                .border(1.dp, FocusColors.HairlineBorder, shape)
                                        },
                                    )
                                    .clickable(enabled = !isFaceUp && !resolvingMismatch) {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        flips += 1
                                        if (firstFlipped < 0) {
                                            firstFlipped = idx
                                        } else {
                                            if (deck[firstFlipped].id == symbol.id) {
                                                val nextMatched = matchedIds + symbol.id
                                                matchedIds = nextMatched
                                                firstFlipped = -1
                                                if (nextMatched.size >= MemoryMatchLogic.SYMBOLS.size) {
                                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                                    latestOnCompleted()
                                                }
                                            } else {
                                                secondFlipped = idx
                                            }
                                        }
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                if (isFaceUp) {
                                    Text(
                                        text = symbol.glyph,
                                        fontSize = 26.sp,
                                        color = symbol.accent,
                                        fontWeight = FontWeight.Bold,
                                    )
                                } else {
                                    Text(
                                        text = "•",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = FocusColors.TextMuted.copy(alpha = 0.55f),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        Text(
            text = "Flip tiles two at a time to match all 8 glowing geometric pairs.",
            style = MaterialTheme.typography.bodySmall,
            color = FocusColors.TextSecondary,
        )
    }
}
