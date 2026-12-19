package com.androidblocker.serious.core.blocker

import app.cash.turbine.test
import com.androidblocker.serious.core.blocker.domain.GauntletLayer
import com.androidblocker.serious.core.blocker.domain.SevenLayerGauntletState
import com.androidblocker.serious.core.blocker.domain.SevenLayerGauntletStateMachine
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SevenLayerGauntletStateMachineTest {

    @Test
    fun `enforces all 7 layers strictly without skipping and unlocks only after Layer 7 passes`() = runTest {
        val machine = SevenLayerGauntletStateMachine(
            expectedPassword = "focus2026",
            expectedPattern = listOf(0, 1, 2, 5, 8),
            expectedCaptcha = "K7M9PQ",
            motivationCooldownSec = 2,
            finalCooldownSec = 2,
        )

        machine.state.test {
            assertEquals(GauntletLayer.LAYER_1_PASSWORD, awaitItem().layer)

            // Cannot skip ahead to Layer 2 or Layer 4
            assertFalse(machine.submitPattern(listOf(0, 1, 2, 5, 8)))
            assertFalse(machine.completeMemoryMatrix())

            // Layer 1: wrong password fails, right password advances
            assertFalse(machine.submitPassword("wrong"))
            assertEquals(1, awaitItem().failedAttempts)
            assertTrue(machine.submitPassword("focus2026"))
            assertEquals(GauntletLayer.LAYER_2_PATTERN, awaitItem().layer)

            // Layer 2: wrong pattern fails, right pattern advances
            assertFalse(machine.submitPattern(listOf(0, 4, 8)))
            assertEquals(2, awaitItem().failedAttempts)
            assertTrue(machine.submitPattern(listOf(0, 1, 2, 5, 8)))
            assertEquals(GauntletLayer.LAYER_3_CAPTCHA, awaitItem().layer)

            // Layer 3: wrong captcha fails, case-insensitive match advances
            assertFalse(machine.submitCaptcha("ZZZZZZ"))
            assertEquals(3, awaitItem().failedAttempts)
            assertTrue(machine.submitCaptcha("k7m9pq"))
            assertEquals(GauntletLayer.LAYER_4_MEMORY_MATRIX, awaitItem().layer)

            // Layer 4: Neon Memory Matrix completion advances
            assertTrue(machine.completeMemoryMatrix())
            assertEquals(GauntletLayer.LAYER_5_MOTIVATION_COOLDOWN, awaitItem().layer)

            // Layer 5: cannot skip 30s (2s in test) motivation cooldown early
            assertFalse(machine.proceedFromMotivation())
            assertEquals(4, awaitItem().failedAttempts)
            machine.tickMotivationCooldown()
            assertEquals(1, awaitItem().motivationCooldownRemainingSec)
            machine.tickMotivationCooldown()
            assertEquals(0, awaitItem().motivationCooldownRemainingSec)
            assertTrue(machine.proceedFromMotivation())
            assertEquals(GauntletLayer.LAYER_6_SLIDING_PUZZLE, awaitItem().layer)

            // Layer 6: Sliding Tile Puzzle completion advances
            assertTrue(machine.completeSlidingPuzzle())
            assertEquals(GauntletLayer.LAYER_7_FINAL_COOLDOWN_AND_PHRASE, awaitItem().layer)

            // Layer 7: cannot submit phrase before cooldown hits 0
            assertFalse(machine.submitFinalPhrase(SevenLayerGauntletState.FINAL_PHRASE))
            assertEquals(5, awaitItem().failedAttempts)
            machine.tickFinalCooldown()
            assertEquals(1, awaitItem().finalCooldownRemainingSec)
            machine.tickFinalCooldown()
            assertEquals(0, awaitItem().finalCooldownRemainingSec)

            // Wrong case phrase fails
            assertFalse(machine.submitFinalPhrase("i choose to lower my shield on purpose"))
            assertEquals(6, awaitItem().failedAttempts)

            // Exact phrase unlocks!
            assertTrue(machine.submitFinalPhrase(SevenLayerGauntletState.FINAL_PHRASE))
            val unlocked = awaitItem()
            assertEquals(GauntletLayer.UNLOCKED, unlocked.layer)
            assertTrue(unlocked.isUnlocked)
        }
    }

    @Test
    fun `reset returns immediately to Layer 1 with fresh cooldown timers`() {
        val machine = SevenLayerGauntletStateMachine(
            expectedPassword = "pass",
            expectedPattern = listOf(0, 1, 2, 3),
            expectedCaptcha = "ABCD23",
            motivationCooldownSec = 30,
            finalCooldownSec = 90,
        )

        assertTrue(machine.submitPassword("pass"))
        assertTrue(machine.submitPattern(listOf(0, 1, 2, 3)))
        assertEquals(GauntletLayer.LAYER_3_CAPTCHA, machine.state.value.layer)

        machine.reset()
        assertEquals(GauntletLayer.LAYER_1_PASSWORD, machine.state.value.layer)
        assertEquals(30, machine.state.value.motivationCooldownRemainingSec)
        assertEquals(90, machine.state.value.finalCooldownRemainingSec)
        assertFalse(machine.state.value.isUnlocked)
    }
}
