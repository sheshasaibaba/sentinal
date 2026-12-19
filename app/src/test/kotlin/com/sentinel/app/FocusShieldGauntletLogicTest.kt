package com.sentinel.app

import com.sentinel.app.ui.apps.AppTimerChangePolicy
import com.sentinel.app.ui.apps.evaluateAppTimerChange
import com.sentinel.app.ui.gauntlet.CaptchaGenerator
import com.sentinel.app.ui.gauntlet.GauntletGameLineup
import com.sentinel.app.ui.gauntlet.MediumChallenge
import com.sentinel.app.ui.gauntlet.MemoryMatchLogic
import com.sentinel.app.ui.gauntlet.MiniMinesweeperLogic
import com.sentinel.app.ui.gauntlet.MiniMinesweeperState
import com.sentinel.app.ui.gauntlet.MiniSudokuLogic
import com.sentinel.app.ui.gauntlet.SchulteGridLogic
import com.sentinel.app.ui.gauntlet.SlidingPuzzleLogic
import com.sentinel.app.ui.gauntlet.StroopColor
import com.sentinel.app.ui.gauntlet.StroopConflictLogic
import com.sentinel.app.ui.gauntlet.SwipeDir
import com.sentinel.app.ui.gauntlet.Tile2048Logic
import com.sentinel.app.ui.gauntlet.TrafficUnblockBoard
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.random.Random

class FocusShieldGauntletLogicTest {

    @Test
    fun `sliding puzzle generates solvable non-solved board and validates moves`() {
        val board = SlidingPuzzleLogic.generateSolvableBoard(shuffleMoves = 14, random = Random(42))
        assertEquals(9, board.size)
        assertEquals((0..8).toSet(), board.toSet())
        assertFalse(SlidingPuzzleLogic.isSolved(board))

        // Moving tile 8 (index 7) into empty (index 8) on solved board and back restores solved state
        val oneMoveAway = SlidingPuzzleLogic.move(SlidingPuzzleLogic.SOLVED_BOARD, 7)
        assertFalse(SlidingPuzzleLogic.isSolved(oneMoveAway))
        val solvedAgain = SlidingPuzzleLogic.move(oneMoveAway, 8)
        assertTrue(SlidingPuzzleLogic.isSolved(solvedAgain))
    }

    @Test
    fun `sliding puzzle multi-tile row and column drag moves whole line cleanly`() {
        // Solved board:
        // 1 2 3
        // 4 5 6
        // 7 8 0 (empty at index 8)
        val rowMove = SlidingPuzzleLogic.lineToEmpty(SlidingPuzzleLogic.SOLVED_BOARD, 6)
        assertEquals(listOf(6, 7), rowMove?.group)
        assertEquals(1, rowMove?.dirCell)
        val afterRow = SlidingPuzzleLogic.applyLine(SlidingPuzzleLogic.SOLVED_BOARD, rowMove!!)
        assertEquals(listOf(1, 2, 3, 4, 5, 6, 0, 7, 8), afterRow)

        val colMove = SlidingPuzzleLogic.lineToEmpty(SlidingPuzzleLogic.SOLVED_BOARD, 2)
        assertEquals(listOf(2, 5), colMove?.group)
        assertEquals(3, colMove?.dirCell)
        val afterCol = SlidingPuzzleLogic.applyLine(SlidingPuzzleLogic.SOLVED_BOARD, colMove!!)
        assertEquals(listOf(1, 2, 0, 4, 5, 3, 7, 8, 6), afterCol)

        // Tile not in empty's row or column cannot slide
        assertEquals(null, SlidingPuzzleLogic.lineToEmpty(SlidingPuzzleLogic.SOLVED_BOARD, 0))
    }

    @Test
    fun `captcha generator produces unambiguous 6-character alphanumeric codes`() {
        val code = CaptchaGenerator.generateCode(length = 6, random = Random(99))
        assertEquals(6, code.length)
        assertFalse(code.contains('0'))
        assertFalse(code.contains('O'))
        assertFalse(code.contains('1'))
        assertFalse(code.contains('I'))
    }

    @Test
    fun `traffic unblock parses all verified levels and validates rail movement and exit win`() {
        assertTrue(TrafficUnblockBoard.VERIFIED_LEVELS.distinct().size >= 3)
        for (level in TrafficUnblockBoard.VERIFIED_LEVELS) {
            val board = TrafficUnblockBoard.parseLevel(level)
            assertEquals(6, board.size)
            assertFalse(board.solved)
        }
        // Minimal 1-piece exit test: hero at (2, 2), len 2 -> freeRange forward is 2 -> move +2 solves it
        val simple = TrafficUnblockBoard.parseLevel("a222h")
        assertEquals(-2..2, simple.freeRange(simple.hero))
        val solved = simple.move(simple.hero.id, 2)
        assertTrue(solved.solved)
    }

    @Test
    fun `2048 merges adjacent equal tiles without double-merging and detects target 128`() {
        val (merged, gained) = Tile2048Logic.slideLine(listOf(2, 2, 4, 4))
        assertEquals(listOf(4, 8, 0, 0), merged)
        assertEquals(12, gained)

        val (noDoubleMerge, gained2) = Tile2048Logic.slideLine(listOf(2, 2, 4, 0))
        assertEquals(listOf(4, 4, 0, 0), noDoubleMerge)
        assertEquals(4, gained2)

        val boardWith64Pair = listOf(
            64, 64, 0, 0,
            0, 0, 0, 0,
            0, 0, 0, 0,
            0, 0, 0, 0,
        )
        val (afterLeft, points) = Tile2048Logic.move(boardWith64Pair, SwipeDir.LEFT, Random(7))
        assertEquals(128, points)
        assertTrue(Tile2048Logic.hasReachedTarget(afterLeft))
    }

    @Test
    fun `minesweeper guarantees safe first tap, flags cells, and clears when all safe cells revealed`() {
        val rng = Random(123)
        val afterFirst = MiniMinesweeperLogic.reveal(MiniMinesweeperState(), index = 12, random = rng)
        assertTrue(afterFirst.initialized)
        assertFalse(afterFirst.hitMine)
        assertTrue(afterFirst.cells[12].revealed)
        assertFalse(afterFirst.cells[12].hasMine)
        assertEquals(5, afterFirst.cells.count { it.hasMine })

        // Reveal every remaining safe cell -> board is cleared
        var state = afterFirst
        for (cell in state.cells) {
            if (!cell.hasMine && !cell.revealed) {
                state = MiniMinesweeperLogic.reveal(state, cell.index, rng)
            }
        }
        assertTrue(state.isCleared)
        assertFalse(state.hitMine)
    }

    @Test
    fun `stroop conflict has 6 distinct colors and always produces incongruent ink vs word`() {
        assertEquals(6, StroopColor.entries.size)
        val rng = Random(55)
        var prev = StroopConflictLogic.nextPrompt(random = rng)
        repeat(20) {
            assertFalse(prev.word == prev.inkColor)
            assertTrue(StroopConflictLogic.isCorrect(prev, prev.inkColor))
            assertFalse(StroopConflictLogic.isCorrect(prev, prev.word))
            prev = StroopConflictLogic.nextPrompt(previous = prev, random = rng)
        }
    }

    @Test
    fun `schulte grid, memory match, mini sudoku, and tiered lineup escalate without duplicates`() {
        val schulte = SchulteGridLogic.generateBoard(Random(11))
        assertEquals(25, schulte.size)
        assertEquals((1..25).toSet(), schulte.toSet())

        val deck = MemoryMatchLogic.generateDeck(Random(22))
        assertEquals(16, deck.size)
        assertEquals(8, deck.map { it.id }.toSet().size)
        assertTrue(deck.groupBy { it.id }.values.all { it.size == 2 })

        val sudoku = MiniSudokuLogic.generatePuzzle(Random(33))
        assertEquals(36, sudoku.givens.size)
        assertFalse(MiniSudokuLogic.isSolved(sudoku.givens))
        assertTrue(MiniSudokuLogic.isSolved(sudoku.solution))
        // Injecting a duplicate in row 0 triggers conflict
        val broken = sudoku.solution.toMutableList().apply { this[0] = this[1] }
        assertTrue(MiniSudokuLogic.hasConflict(broken, 0))
        assertFalse(MiniSudokuLogic.isSolved(broken))

        // 30 random gauntlet lineups: Layer 4 & Layer 6 are ALWAYS distinct Medium games
        repeat(30) {
            val lineup = GauntletGameLineup.random()
            assertFalse(lineup.layer4Medium == lineup.layer6Medium)
        }
    }

    @Test
    fun `gauntlet lineup excludes sudoku when user opted out during onboarding`() {
        repeat(100) {
            val lineup = GauntletGameLineup.random(includeSudoku = false)
            assertFalse(lineup.layer4Medium == MediumChallenge.MINI_SUDOKU)
            assertFalse(lineup.layer6Medium == MediumChallenge.MINI_SUDOKU)
            assertFalse(lineup.layer4Medium == lineup.layer6Medium)
        }

        // When opted in, Sudoku appears in the pool
        var sawSudoku = false
        repeat(100) {
            val lineup = GauntletGameLineup.random(includeSudoku = true)
            if (lineup.layer4Medium == MediumChallenge.MINI_SUDOKU ||
                lineup.layer6Medium == MediumChallenge.MINI_SUDOKU
            ) {
                sawSudoku = true
            }
        }
        assertTrue(sawSudoku)
    }

    @Test
    fun `app timer policy warns on decrease in strict mode and requires gauntlet on increase`() {
        // Strict mode ON: decreasing 2h -> 1h warns without requiring gauntlet
        assertEquals(
            AppTimerChangePolicy.WARN_IRREVERSIBLE_TIGHTEN,
            evaluateAppTimerChange(existingLimitMinutes = 120, newLimitMinutes = 60, isStrictLockEnabled = true),
        )
        // Strict mode ON: lowering to instant block (0m) warns without requiring gauntlet
        assertEquals(
            AppTimerChangePolicy.WARN_IRREVERSIBLE_TIGHTEN,
            evaluateAppTimerChange(existingLimitMinutes = 60, newLimitMinutes = 0, isStrictLockEnabled = true),
        )
        // Strict mode ON: setting a new limit on an unlimited app warns
        assertEquals(
            AppTimerChangePolicy.WARN_IRREVERSIBLE_TIGHTEN,
            evaluateAppTimerChange(existingLimitMinutes = null, newLimitMinutes = 60, isStrictLockEnabled = true),
        )
        // Strict mode ON: increasing 1h -> 2h requires gauntlet
        assertEquals(
            AppTimerChangePolicy.REQUIRE_GAUNTLET,
            evaluateAppTimerChange(existingLimitMinutes = 60, newLimitMinutes = 120, isStrictLockEnabled = true),
        )
        // Strict mode ON: increasing 0m -> 15m requires gauntlet
        assertEquals(
            AppTimerChangePolicy.REQUIRE_GAUNTLET,
            evaluateAppTimerChange(existingLimitMinutes = 0, newLimitMinutes = 15, isStrictLockEnabled = true),
        )
        // Strict mode ON: unchanged value saves directly
        assertEquals(
            AppTimerChangePolicy.ALLOW_DIRECT,
            evaluateAppTimerChange(existingLimitMinutes = 60, newLimitMinutes = 60, isStrictLockEnabled = true),
        )
        // Strict mode OFF: any direction saves directly
        assertEquals(
            AppTimerChangePolicy.ALLOW_DIRECT,
            evaluateAppTimerChange(existingLimitMinutes = 60, newLimitMinutes = 120, isStrictLockEnabled = false),
        )
        assertEquals(
            AppTimerChangePolicy.ALLOW_DIRECT,
            evaluateAppTimerChange(existingLimitMinutes = 120, newLimitMinutes = 60, isStrictLockEnabled = false),
        )
    }
}
