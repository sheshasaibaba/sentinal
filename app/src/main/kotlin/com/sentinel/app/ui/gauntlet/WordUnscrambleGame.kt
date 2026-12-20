package com.sentinel.app.ui.gauntlet

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sentinel.app.ui.theme.FocusColors
import com.sentinel.app.ui.theme.StatusPill
import com.sentinel.app.ui.theme.TabularNumStyle
import kotlinx.coroutines.delay
import java.security.SecureRandom
import kotlin.random.Random
import kotlin.random.asKotlinRandom

data class WordPuzzleRound(
    val targetWord: String,
    val scrambledLetters: List<Char>,
)

object WordUnscrambleLogic {
    val WORD_BANK: List<String> = listOf(
        "FOCUS", "CLEAR", "QUIET", "BRAIN", "HABIT", "LIGHT", "WATER", "PLANT",
        "CLOUD", "RIVER", "STONE", "BEACH", "TRAIN", "CHAIR", "TABLE", "CLOCK",
        "BREAD", "FRUIT", "SLEEP", "DREAM", "SMILE", "PEACE", "TRUST", "BRAVE",
        "CRAFT", "SPARK", "SHIFT", "TRACK", "FRAME", "SCALE", "BLOOM", "EARTH",
        "BRIDGE", "PLANET", "GARDEN", "WINDOW", "MARKET", "SPRING", "WINTER",
        "FOREST", "SILVER", "STREAM", "ANCHOR", "CANDLE", "SHIELD", "TARGET",
    )

    fun generateRounds(count: Int = 4, random: Random = SecureRandom().asKotlinRandom()): List<WordPuzzleRound> {
        val chosen = WORD_BANK.shuffled(random).take(count.coerceIn(1, WORD_BANK.size))
        return chosen.map { word ->
            val chars = word.toList()
            var scrambled = chars.shuffled(random)
            var attempts = 0
            while (scrambled.joinToString("") == word && attempts < 12) {
                scrambled = chars.shuffled(random)
                attempts++
            }
            if (scrambled.joinToString("") == word && scrambled.size >= 2) {
                scrambled = scrambled.drop(1) + scrambled.first()
            }
            WordPuzzleRound(targetWord = word, scrambledLetters = scrambled)
        }
    }

    fun isWordSolved(round: WordPuzzleRound, pickedIndices: List<Int>): Boolean {
        if (pickedIndices.size != round.targetWord.length) return false
        val built = buildString(pickedIndices.size) {
            for (idx in pickedIndices) {
                append(round.scrambledLetters.getOrNull(idx) ?: return false)
            }
        }
        return built == round.targetWord
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WordUnscrambleGame(
    onCompleted: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalHapticFeedback.current
    val rounds = remember { WordUnscrambleLogic.generateRounds(count = 4) }
    var roundIndex by remember { mutableIntStateOf(0) }
    var pickedIndices by remember { mutableStateOf<List<Int>>(emptyList()) }
    var wrongFlash by remember { mutableStateOf(false) }

    val currentRound = rounds[roundIndex]

    LaunchedEffect(wrongFlash) {
        if (wrongFlash) {
            delay(450L)
            wrongFlash = false
            pickedIndices = emptyList()
        }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StatusPill(
                text = "Word ${roundIndex + 1} of ${rounds.size}",
                accentColor = if (wrongFlash) FocusColors.Rose else FocusColors.Indigo,
            )
            Text(
                text = "${currentRound.targetWord.length} letters",
                style = MaterialTheme.typography.labelMedium.merge(TabularNumStyle),
                color = FocusColors.TextSecondary,
            )
        }

        Text(
            text = if (wrongFlash) {
                "Not quite. Try again."
            } else {
                "Tap the letters in order to spell the word. Tap a filled box to remove it."
            },
            style = MaterialTheme.typography.bodySmall,
            color = if (wrongFlash) FocusColors.Rose else FocusColors.TextSecondary,
            modifier = Modifier.fillMaxWidth(),
        )

        // Answer slots (responsive width so 6-letter words never overflow 360dp phones)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        ) {
            for (slot in currentRound.targetWord.indices) {
                val pickedIdx = pickedIndices.getOrNull(slot)
                val letter = pickedIdx?.let { currentRound.scrambledLetters[it] }
                val borderColor = when {
                    wrongFlash -> FocusColors.Rose
                    letter != null -> FocusColors.Emerald
                    else -> FocusColors.HairlineBorder
                }
                Box(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .widthIn(max = 46.dp)
                        .aspectRatio(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (letter != null) FocusColors.SurfaceElevated else FocusColors.Canvas)
                        .border(1.5.dp, borderColor, RoundedCornerShape(12.dp))
                        .clickable(enabled = letter != null && !wrongFlash) {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            pickedIndices = pickedIndices.filterIndexed { i, _ -> i != slot }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    if (letter != null) {
                        Text(
                            text = letter.toString(),
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            color = FocusColors.TextPrimary,
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(4.dp))

        // Scrambled letter tiles
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            currentRound.scrambledLetters.forEachIndexed { idx, ch ->
                val isUsed = idx in pickedIndices
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(
                            if (isUsed) FocusColors.Canvas else FocusColors.Indigo.copy(alpha = 0.22f),
                        )
                        .border(
                            width = 1.5.dp,
                            color = if (isUsed) FocusColors.HairlineBorder else FocusColors.Indigo,
                            shape = RoundedCornerShape(14.dp),
                        )
                        .clickable(enabled = !isUsed && !wrongFlash) {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            val next = pickedIndices + idx
                            pickedIndices = next
                            if (next.size == currentRound.targetWord.length) {
                                if (WordUnscrambleLogic.isWordSolved(currentRound, next)) {
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    if (roundIndex + 1 >= rounds.size) {
                                        onCompleted()
                                    } else {
                                        roundIndex += 1
                                        pickedIndices = emptyList()
                                    }
                                } else {
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    wrongFlash = true
                                }
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = ch.toString(),
                        fontSize = 21.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (isUsed) FocusColors.TextMuted.copy(alpha = 0.3f) else FocusColors.TextPrimary,
                    )
                }
            }
        }

        if (pickedIndices.isNotEmpty() && !wrongFlash) {
            OutlinedButton(
                onClick = { pickedIndices = emptyList() },
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, FocusColors.HairlineBorder),
            ) {
                Text("Clear letters", color = FocusColors.TextSecondary)
            }
        }
    }
}
