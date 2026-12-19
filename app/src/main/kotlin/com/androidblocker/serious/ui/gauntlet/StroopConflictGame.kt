package com.androidblocker.serious.ui.gauntlet

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.unit.sp
import com.androidblocker.serious.ui.theme.FocusColors
import com.androidblocker.serious.ui.theme.StatusPill
import com.androidblocker.serious.ui.theme.TabularNumStyle
import java.security.SecureRandom
import kotlin.random.Random
import kotlin.random.asKotlinRandom

enum class StroopColor(val label: String, val color: Color) {
    ROSE("RED", Color(0xFFF43F5E)),
    EMERALD("GREEN", Color(0xFF10B981)),
    CYAN("BLUE", Color(0xFF06B6D4)),
    AMBER("YELLOW", Color(0xFFF59E0B)),
    VIOLET("PURPLE", Color(0xFFA855F7)),
    ORANGE("ORANGE", Color(0xFFF97316)),
}

data class StroopPrompt(
    val word: StroopColor,
    val inkColor: StroopColor,
)

object StroopConflictLogic {
    const val TARGET_STREAK = 10

    /** Always generates an incongruent prompt (word != inkColor) to force deliberate focus. */
    fun nextPrompt(
        previous: StroopPrompt? = null,
        random: Random = SecureRandom().asKotlinRandom(),
    ): StroopPrompt {
        val all = StroopColor.entries
        var word = all[random.nextInt(all.size)]
        val inkCandidates = all.filter { it != word }
        var ink = inkCandidates[random.nextInt(inkCandidates.size)]
        if (previous != null && word == previous.word && ink == previous.inkColor) {
            word = all[(word.ordinal + 1) % all.size]
            ink = all.first { it != word }
        }
        return StroopPrompt(word = word, inkColor = ink)
    }

    fun isCorrect(prompt: StroopPrompt, chosen: StroopColor): Boolean = chosen == prompt.inkColor
}

/**
 * Cognitive Stroop Color Conflict challenge:
 * Forces deliberate prefrontal-cortex engagement by displaying a color word in a conflicting ink.
 * Tap the INK COLOR (never the word) 10 times in a row — any mistake resets the streak to 0.
 */
@Composable
fun StroopConflictGame(
    onCompleted: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalHapticFeedback.current
    val latestOnCompleted by rememberUpdatedState(onCompleted)
    val rng = remember { SecureRandom().asKotlinRandom() }

    var streak by remember { mutableIntStateOf(0) }
    var prompt by remember { mutableStateOf(StroopConflictLogic.nextPrompt(random = rng)) }
    var lastError by remember { mutableStateOf(false) }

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
                text = "Streak: $streak / ${StroopConflictLogic.TARGET_STREAK}",
                accentColor = if (lastError) FocusColors.Rose else FocusColors.Emerald,
            )
            StatusPill(text = "TAP INK COLOR", accentColor = FocusColors.Indigo)
        }

        // Recessed Carbon Display Screen showing the conflicting word
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(118.dp)
                .clip(RoundedCornerShape(18.dp))
                .recessedHardwareTray(
                    cornerRadius = 18.dp,
                    showScrews = true,
                    accentBorder = if (lastError) FocusColors.Rose else FocusColors.HairlineBorder,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = prompt.word.label,
                fontSize = 36.sp,
                color = prompt.inkColor.color,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 3.sp,
            )
        }

        // 3×2 Matte-Rubber MPC Color Pad Buttons (6 distinct colors)
        val rows = remember { StroopColor.entries.chunked(2) }
        val padShape = remember { RoundedCornerShape(12.dp) }
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            for (row in rows) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    for (option in row) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(54.dp)
                                .clip(padShape)
                                .materialSurface(
                                    shape = padShape,
                                    base = Color(0xFF1F2028),
                                    material = SurfaceMaterial.MATTE_RUBBER,
                                    seed = option.ordinal * 53,
                                    glow = option.color,
                                    glowAlpha = 0.22f,
                                )
                                .border(1.2.dp, option.color.copy(alpha = 0.72f), padShape)
                                .clickable {
                                    if (StroopConflictLogic.isCorrect(prompt, option)) {
                                        lastError = false
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        val nextStreak = streak + 1
                                        if (nextStreak >= StroopConflictLogic.TARGET_STREAK) {
                                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                            latestOnCompleted()
                                        } else {
                                            streak = nextStreak
                                            prompt = StroopConflictLogic.nextPrompt(prompt, rng)
                                        }
                                    } else {
                                        lastError = true
                                        streak = 0
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        prompt = StroopConflictLogic.nextPrompt(prompt, rng)
                                    }
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = option.label,
                                style = MaterialTheme.typography.titleSmall.merge(TabularNumStyle),
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
            }
        }

        Text(
            text = if (lastError) {
                "Wrong ink color! Streak reset to 0 — ignore the word, tap the ink."
            } else {
                "Ignore what the word says — tap the button matching the INK COLOR 10 times in a row."
            },
            style = MaterialTheme.typography.bodySmall,
            color = if (lastError) FocusColors.Rose else FocusColors.TextSecondary,
        )
    }
}
