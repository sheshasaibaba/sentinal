package com.sentinel.app.core.data.datastore

import android.content.Context
import com.sentinel.app.core.data.security.RecoveryTimerState

/**
 * Independent persistence mirror for the 24-hour credential recovery countdown so that corruption
 * or replacement of the primary `focus_shield_settings` DataStore file does not wipe an active
 * recovery timer's progress.
 */
interface RecoveryTimerBackupStore {
    fun load(): RecoveryTimerState
    fun save(state: RecoveryTimerState)
    fun clear()
}

object NoOpRecoveryTimerBackupStore : RecoveryTimerBackupStore {
    override fun load(): RecoveryTimerState = RecoveryTimerState()
    override fun save(state: RecoveryTimerState) = Unit
    override fun clear() = Unit
}

class SharedPreferencesRecoveryTimerBackupStore(
    context: Context,
) : RecoveryTimerBackupStore {

    private val prefs by lazy {
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    override fun load(): RecoveryTimerState = runCatching {
        val active = prefs.getBoolean(KEY_ACTIVE, false)
        if (!active) return RecoveryTimerState()
        RecoveryTimerState(
            isActive = true,
            accumulatedMs = prefs.getLong(KEY_ACCUMULATED_MS, 0L).coerceAtLeast(0L),
            lastAnchorElapsedMs = prefs.getLong(KEY_ANCHOR_ELAPSED_MS, 0L).coerceAtLeast(0L),
            lastAnchorEpochMs = prefs.getLong(KEY_ANCHOR_EPOCH_MS, 0L).coerceAtLeast(0L),
            rebootWallCreditUsedMs = prefs.getLong(KEY_REBOOT_WALL_CREDIT_MS, 0L).coerceAtLeast(0L),
        )
    }.getOrDefault(RecoveryTimerState())

    override fun save(state: RecoveryTimerState) {
        runCatching {
            prefs.edit()
                .putBoolean(KEY_ACTIVE, state.isActive)
                .putLong(KEY_ACCUMULATED_MS, state.accumulatedMs)
                .putLong(KEY_ANCHOR_ELAPSED_MS, state.lastAnchorElapsedMs)
                .putLong(KEY_ANCHOR_EPOCH_MS, state.lastAnchorEpochMs)
                .putLong(KEY_REBOOT_WALL_CREDIT_MS, state.rebootWallCreditUsedMs)
                .commit()
        }
    }

    override fun clear() {
        runCatching {
            prefs.edit().clear().commit()
        }
    }

    private companion object {
        const val PREFS_NAME = "sentinel_recovery_timer_backup"
        const val KEY_ACTIVE = "active"
        const val KEY_ACCUMULATED_MS = "accumulated_ms"
        const val KEY_ANCHOR_ELAPSED_MS = "anchor_elapsed_ms"
        const val KEY_ANCHOR_EPOCH_MS = "anchor_epoch_ms"
        const val KEY_REBOOT_WALL_CREDIT_MS = "reboot_wall_credit_ms"
    }
}
