package com.androidblocker.serious.core.data

import com.androidblocker.serious.core.data.model.FocusShieldSettings
import com.androidblocker.serious.core.data.security.RecoveryKeyGenerator
import com.androidblocker.serious.core.data.security.RecoveryTimerEngine
import com.androidblocker.serious.core.data.security.SecretHasher
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class RecoverySecurityTest {

    private val hourMs = 60L * 60L * 1000L

    @Test
    fun `recovery key generator formats 16 unambiguous chars and verifies case-insensitively without hyphens`() {
        val key = RecoveryKeyGenerator.generate()
        assertEquals(19, key.length) // XXXX-XXXX-XXXX-XXXX
        assertEquals(3, key.count { it == '-' })
        val normalized = RecoveryKeyGenerator.normalize(key)
        assertEquals(16, normalized.length)

        val settings = FocusShieldSettings(
            recoveryKeyHash = SecretHasher.hash(normalized),
        )
        assertTrue(settings.hasRecoveryKeyConfigured)
        assertTrue(settings.verifyRecoveryKey(key))
        assertTrue(settings.verifyRecoveryKey(normalized.lowercase()))
        assertFalse(settings.verifyRecoveryKey("AAAA-BBBB-CCCC-DDDD"))
        assertFalse(settings.verifyRecoveryKey("short"))
    }

    @Test
    fun `24h recovery timer ignores wall-clock jumps during same boot`() {
        val t0Epoch = 1_700_000_000_000L
        val t0Elapsed = 10_000L
        val started = RecoveryTimerEngine.start(nowElapsedMs = t0Elapsed, nowEpochMs = t0Epoch)

        // User advances system clock by +48 hours while only 2 real hours passed on monotonic clock
        val afterJump = RecoveryTimerEngine.advance(
            state = started,
            nowElapsedMs = t0Elapsed + 2 * hourMs,
            nowEpochMs = t0Epoch + 48 * hourMs,
        )
        assertEquals(2 * hourMs, afterJump.accumulatedMs)
        assertFalse(RecoveryTimerEngine.isReadyToReset(afterJump, t0Elapsed + 2 * hourMs, t0Epoch + 48 * hourMs))
    }

    @Test
    fun `24h recovery timer never loses 23 hours of progress across a phone reboot`() {
        val t0Epoch = 1_700_000_000_000L
        val t0Elapsed = 50_000L
        val started = RecoveryTimerEngine.start(nowElapsedMs = t0Elapsed, nowEpochMs = t0Epoch)

        // 23 hours elapse normally
        val at23h = RecoveryTimerEngine.advance(
            state = started,
            nowElapsedMs = t0Elapsed + 23 * hourMs,
            nowEpochMs = t0Epoch + 23 * hourMs,
        )
        assertEquals(23 * hourMs, at23h.accumulatedMs)
        assertEquals(1 * hourMs, RecoveryTimerEngine.remainingMs(at23h, t0Elapsed + 23 * hourMs, t0Epoch + 23 * hourMs))

        // Phone reboots! elapsedRealtime resets to 30 seconds after boot; wall clock moved +5 minutes
        val afterReboot = RecoveryTimerEngine.advance(
            state = at23h,
            nowElapsedMs = 30_000L,
            nowEpochMs = t0Epoch + 23 * hourMs + 5 * 60_000L,
        )
        assertEquals(23 * hourMs + 5 * 60_000L, afterReboot.accumulatedMs)

        // 55 minutes later -> reaches 24h cleanly!
        assertTrue(
            RecoveryTimerEngine.isReadyToReset(
                state = afterReboot,
                nowElapsedMs = 30_000L + 55 * 60_000L,
                nowEpochMs = t0Epoch + 24 * hourMs,
            ),
        )
    }

    @Test
    fun `clock jump plus reboot cannot bypass 24h in one shot and backward clock never subtracts`() {
        val t0Epoch = 1_700_000_000_000L
        val t0Elapsed = 100_000L
        val started = RecoveryTimerEngine.start(nowElapsedMs = t0Elapsed, nowEpochMs = t0Epoch)

        // Try setting clock +30h and rebooting immediately -> capped at 12h max credit per reboot
        val afterCheatReboot = RecoveryTimerEngine.advance(
            state = started,
            nowElapsedMs = 10_000L,
            nowEpochMs = t0Epoch + 30 * hourMs,
        )
        assertEquals(12 * hourMs, afterCheatReboot.accumulatedMs)
        assertFalse(RecoveryTimerEngine.isReadyToReset(afterCheatReboot, 10_000L, t0Epoch + 30 * hourMs))

        // Moving clock backward and rebooting never reduces accumulatedMs
        val afterBackClockReboot = RecoveryTimerEngine.advance(
            state = afterCheatReboot,
            nowElapsedMs = 5_000L,
            nowEpochMs = t0Epoch - 10 * hourMs,
        )
        assertTrue(afterBackClockReboot.accumulatedMs >= 12 * hourMs)
    }
}
