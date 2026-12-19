package com.androidblocker.serious.ui.gauntlet

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.androidblocker.serious.ui.theme.FocusShieldTheme
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test

class TactileBlockSlideGameTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun holdAndSlideMovesTileRepeatedlyAndVerticalColumnInsideScroll() {
        // Non-solved board with empty at bottom-right (index 8):
        // 1 2 3
        // 4 5 6
        // 8 7 0
        var solved = false
        composeRule.setContent {
            FocusShieldTheme {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
                ) {
                    TactileBlockSlideGame(
                        initialBoard = listOf(1, 2, 3, 4, 5, 6, 8, 7, 0),
                        onSolved = { solved = true },
                    )
                }
            }
        }

        val boardNode = composeRule.onNodeWithTag("slide_puzzle_board")
        composeRule.onNodeWithText("Moves: 0").assertIsDisplayed()

        // 1. Hold & slowly drag tile 7 (col=1, row=2) right into empty slot (col=2, row=2)
        boardNode.performTouchInput {
            val cell = width / 3f
            val start = Offset(cell * 1.5f, cell * 2.5f)
            down(start)
            moveTo(Offset(cell * 2.1f, cell * 2.5f), delayMillis = 120)
            up()
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Moves: 1").assertIsDisplayed()

        // 2. Hold & drag the SAME tile (7, now at col=2, row=2) BACK left into col=1, row=2!
        boardNode.performTouchInput {
            val cell = width / 3f
            val start = Offset(cell * 2.5f, cell * 2.5f)
            down(start)
            moveTo(Offset(cell * 1.8f, cell * 2.5f), delayMillis = 120)
            up()
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Moves: 2").assertIsDisplayed()

        // 3. Hold & drag whole rightmost column (tile 3 at col=2, row=0) VERTICALLY down inside verticalScroll!
        boardNode.performTouchInput {
            val cell = width / 3f
            val start = Offset(cell * 2.5f, cell * 0.5f)
            down(start)
            moveTo(Offset(cell * 2.5f, cell * 1.2f), delayMillis = 140)
            up()
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Moves: 3").assertIsDisplayed()

        // 4. Tiny pull (< 25%) and release should snap back WITHOUT counting a move
        boardNode.performTouchInput {
            val cell = width / 3f
            // Empty is now at col=2, row=0; tile 2 is at col=1, row=0
            val start = Offset(cell * 1.5f, cell * 0.5f)
            down(start)
            moveTo(Offset(cell * 1.70f, cell * 0.5f), delayMillis = 120)
            up()
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Moves: 3").assertIsDisplayed()
        assertFalse(solved)
    }
}
