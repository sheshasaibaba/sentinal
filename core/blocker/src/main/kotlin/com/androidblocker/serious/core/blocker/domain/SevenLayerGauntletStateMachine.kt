package com.androidblocker.serious.core.blocker.domain

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class GauntletLayer(val stepNumber: Int) {
    LAYER_1_PASSWORD(1),
    LAYER_2_PATTERN(2),
    LAYER_3_CAPTCHA(3),
    LAYER_4_MEMORY_MATRIX(4),
    LAYER_5_MOTIVATION_COOLDOWN(5),
    LAYER_6_SLIDING_PUZZLE(6),
    LAYER_7_FINAL_COOLDOWN_AND_PHRASE(7),
    UNLOCKED(8),
}

data class SevenLayerGauntletState(
    val layer: GauntletLayer = GauntletLayer.LAYER_1_PASSWORD,
    val motivationCooldownRemainingSec: Int = MOTIVATION_COOLDOWN_SECONDS,
    val finalCooldownRemainingSec: Int = FINAL_COOLDOWN_SECONDS,
    val failedAttempts: Int = 0,
    val errorMessage: String? = null,
) {
    val isUnlocked: Boolean get() = layer == GauntletLayer.UNLOCKED

    companion object {
        const val MOTIVATION_COOLDOWN_SECONDS = 30
        const val FINAL_COOLDOWN_SECONDS = 90
        const val FINAL_PHRASE = "I choose to lower my shield on purpose"
    }
}

/**
 * Pure, non-bypassable 7-Layer Unlock Gauntlet state machine.
 * Calling [reset] returns immediately to Layer 1 with fresh timers.
 */
class SevenLayerGauntletStateMachine(
    private val expectedPassword: String,
    private val expectedPattern: List<Int>,
    private var expectedCaptcha: String,
    private val motivationCooldownSec: Int = SevenLayerGauntletState.MOTIVATION_COOLDOWN_SECONDS,
    private val finalCooldownSec: Int = SevenLayerGauntletState.FINAL_COOLDOWN_SECONDS,
) {
    private val _state = MutableStateFlow(
        SevenLayerGauntletState(
            layer = GauntletLayer.LAYER_1_PASSWORD,
            motivationCooldownRemainingSec = motivationCooldownSec.coerceAtLeast(1),
            finalCooldownRemainingSec = finalCooldownSec.coerceAtLeast(1),
        ),
    )
    val state: StateFlow<SevenLayerGauntletState> = _state.asStateFlow()

    fun updateExpectedCaptcha(newCode: String) {
        expectedCaptcha = newCode
    }

    fun reset() {
        _state.value = SevenLayerGauntletState(
            layer = GauntletLayer.LAYER_1_PASSWORD,
            motivationCooldownRemainingSec = motivationCooldownSec.coerceAtLeast(1),
            finalCooldownRemainingSec = finalCooldownSec.coerceAtLeast(1),
        )
    }

    fun submitPassword(input: String): Boolean {
        if (_state.value.layer != GauntletLayer.LAYER_1_PASSWORD) return false
        return if (input == expectedPassword) {
            _state.update { it.copy(layer = GauntletLayer.LAYER_2_PATTERN, errorMessage = null) }
            true
        } else {
            fail("Incorrect Master Password.")
        }
    }

    fun submitPattern(drawnPattern: List<Int>): Boolean {
        if (_state.value.layer != GauntletLayer.LAYER_2_PATTERN) return false
        return if (drawnPattern == expectedPattern) {
            _state.update { it.copy(layer = GauntletLayer.LAYER_3_CAPTCHA, errorMessage = null) }
            true
        } else {
            fail("Pattern did not match.")
        }
    }

    fun submitCaptcha(input: String): Boolean {
        if (_state.value.layer != GauntletLayer.LAYER_3_CAPTCHA) return false
        return if (input.trim().equals(expectedCaptcha, ignoreCase = true)) {
            _state.update { it.copy(layer = GauntletLayer.LAYER_4_MEMORY_MATRIX, errorMessage = null) }
            true
        } else {
            fail("Captcha mismatch.")
        }
    }

    fun completeMemoryMatrix(): Boolean {
        if (_state.value.layer != GauntletLayer.LAYER_4_MEMORY_MATRIX) return false
        _state.update { it.copy(layer = GauntletLayer.LAYER_5_MOTIVATION_COOLDOWN, errorMessage = null) }
        return true
    }

    fun tickMotivationCooldown() {
        _state.update { current ->
            if (current.layer != GauntletLayer.LAYER_5_MOTIVATION_COOLDOWN) return@update current
            current.copy(
                motivationCooldownRemainingSec = (current.motivationCooldownRemainingSec - 1).coerceAtLeast(0),
            )
        }
    }

    fun proceedFromMotivation(): Boolean {
        val current = _state.value
        if (current.layer != GauntletLayer.LAYER_5_MOTIVATION_COOLDOWN) return false
        if (current.motivationCooldownRemainingSec > 0) {
            return fail("Wait ${current.motivationCooldownRemainingSec}s to continue.")
        }
        _state.update { it.copy(layer = GauntletLayer.LAYER_6_SLIDING_PUZZLE, errorMessage = null) }
        return true
    }

    fun completeSlidingPuzzle(): Boolean {
        if (_state.value.layer != GauntletLayer.LAYER_6_SLIDING_PUZZLE) return false
        _state.update { it.copy(layer = GauntletLayer.LAYER_7_FINAL_COOLDOWN_AND_PHRASE, errorMessage = null) }
        return true
    }

    fun tickFinalCooldown() {
        _state.update { current ->
            if (current.layer != GauntletLayer.LAYER_7_FINAL_COOLDOWN_AND_PHRASE) return@update current
            current.copy(
                finalCooldownRemainingSec = (current.finalCooldownRemainingSec - 1).coerceAtLeast(0),
            )
        }
    }

    fun submitFinalPhrase(input: String): Boolean {
        val current = _state.value
        if (current.layer != GauntletLayer.LAYER_7_FINAL_COOLDOWN_AND_PHRASE) return false
        if (current.finalCooldownRemainingSec > 0) {
            return fail("Wait ${current.finalCooldownRemainingSec}s before lowering shield.")
        }
        val normalized = input.trim().replace(Regex("\\s+"), " ")
        return if (normalized == SevenLayerGauntletState.FINAL_PHRASE) {
            _state.update { it.copy(layer = GauntletLayer.UNLOCKED, errorMessage = null) }
            true
        } else {
            fail("Confirmation phrase must match exactly (case-sensitive).")
        }
    }

    private fun fail(message: String): Boolean {
        _state.update { it.copy(failedAttempts = it.failedAttempts + 1, errorMessage = message) }
        return false
    }
}
