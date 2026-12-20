package com.sentinel.app.core.data

import com.sentinel.app.core.data.model.FocusShieldSettings
import com.sentinel.app.core.data.security.RecoveryKeyGenerator
import com.sentinel.app.core.data.security.RecoveryTimerEngine
import com.sentinel.app.core.data.security.SecretHasher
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
    fun `repeated clock jumps plus reboots are cumulatively capped and backward clock never subtracts`() {
        val t0Epoch = 1_700_000_000_000L
        val t0Elapsed = 100_000L
        val started = RecoveryTimerEngine.start(nowElapsedMs = t0Elapsed, nowEpochMs = t0Epoch)

        // Try setting clock +30h and rebooting -> capped at cumulative 4h wall-clock budget
        val afterCheatReboot1 = RecoveryTimerEngine.advance(
            state = started,
            nowElapsedMs = 10_000L,
            nowEpochMs = t0Epoch + 30 * hourMs,
        )
        assertEquals(RecoveryTimerEngine.MAX_TOTAL_REBOOT_WALL_CREDIT_MS, afterCheatReboot1.accumulatedMs)
        assertFalse(RecoveryTimerEngine.isReadyToReset(afterCheatReboot1, 10_000L, t0Epoch + 30 * hourMs))

        // Wait 1 minute on same boot, then jump clock +30h and reboot a second time -> wall budget exhausted!
        val afterBriefWait = RecoveryTimerEngine.advance(
            state = afterCheatReboot1,
            nowElapsedMs = 70_000L,
            nowEpochMs = t0Epoch + 30 * hourMs + 60_000L,
        )
        val afterCheatReboot2 = RecoveryTimerEngine.advance(
            state = afterBriefWait,
            nowElapsedMs = 5_000L,
            nowEpochMs = t0Epoch + 60 * hourMs,
        )
        // Only the 5s monotonic boot uptime + 60s brief wait should be added beyond the 4h wall cap.
        assertEquals(
            RecoveryTimerEngine.MAX_TOTAL_REBOOT_WALL_CREDIT_MS + 65_000L,
            afterCheatReboot2.accumulatedMs,
        )
        assertFalse(RecoveryTimerEngine.isReadyToReset(afterCheatReboot2, 5_000L, t0Epoch + 60 * hourMs))

        // Moving clock backward and rebooting never reduces accumulatedMs
        val afterBackClockReboot = RecoveryTimerEngine.advance(
            state = afterCheatReboot2,
            nowElapsedMs = 3_000L,
            nowEpochMs = t0Epoch - 10 * hourMs,
        )
        assertTrue(afterBackClockReboot.accumulatedMs >= afterCheatReboot2.accumulatedMs)
    }
}
