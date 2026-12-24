package com.sentinel.app.core.data.repository

import com.sentinel.app.core.data.db.RewireBypassLogEntity
import com.sentinel.app.core.data.db.RewireDao
import com.sentinel.app.core.data.db.RewirePolicySnapshotEntity
import com.sentinel.app.core.data.db.RewireScheduleEntity
import com.sentinel.app.core.data.rewire.PolicyEvaluator
import com.sentinel.app.core.data.rewire.RewirePhase
import com.sentinel.app.core.data.rewire.RewireSchedule
import com.sentinel.app.core.data.rewire.RewireStateMachine
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.LocalDate
import java.time.LocalTime

interface RewireRepository {
    val schedules: Flow<List<RewireSchedule>>
    val enabledSchedules: Flow<List<RewireSchedule>>

    suspend fun enableForApp(
        packageName: String,
        displayName: String,
        domains: List<String> = emptyList(),
        nowEpochMs: Long = System.currentTimeMillis(),
    )

    suspend fun enableForDomain(
        domain: String,
        nowEpochMs: Long = System.currentTimeMillis(),
    )

    suspend fun disableTarget(targetId: String)

    suspend fun grantMindfulSession(
        targetId: String,
        intentionText: String,
        nowEpochMs: Long = System.currentTimeMillis(),
    )

    suspend fun consumePass(
        targetId: String,
        intentionText: String,
        nowEpochMs: Long = System.currentTimeMillis(),
    )

    suspend fun recordSlip(
        targetId: String,
        intentionText: String,
        hold48Hours: Boolean,
        nowEpochMs: Long = System.currentTimeMillis(),
    )

    suspend fun recordAppExit(
        packageName: String,
        nowEpochMs: Long = System.currentTimeMillis(),
    )

    suspend fun runDailyPhaseEvaluation(
        nowEpochMs: Long = System.currentTimeMillis(),
        todayIsoDate: String = LocalDate.now().toString(),
        minuteOfDay: Int = currentMinuteOfDay(),
    )

    companion object {
        fun appTargetId(packageName: String): String = "app:$packageName"
        fun domainTargetId(domain: String): String = "domain:${domain.trim().lowercase()}"

        fun currentMinuteOfDay(): Int {
            val now = LocalTime.now()
            return now.hour * 60 + now.minute
        }
    }
}

class RoomRewireRepository(
    private val dao: RewireDao,
) : RewireRepository {

    override val schedules: Flow<List<RewireSchedule>> =
        dao.observeAllSchedules().map { list -> list.map { it.toDomain() } }

    override val enabledSchedules: Flow<List<RewireSchedule>> =
        dao.observeEnabledSchedules().map { list -> list.map { it.toDomain() } }

    override suspend fun enableForApp(
        packageName: String,
        displayName: String,
        domains: List<String>,
        nowEpochMs: Long,
    ) {
        val targetId = RewireRepository.appTargetId(packageName)
        val existing = dao.getScheduleById(targetId)?.toDomain()
        val updated = existing?.copy(
            displayName = displayName,
            domains = if (domains.isNotEmpty()) domains else existing.domains,
            enabled = true,
        ) ?: RewireSchedule(
            targetId = targetId,
            displayName = displayName,
            packageName = packageName,
            domains = domains,
            phase = RewirePhase.PHASE_1,
            phaseStartedAtMs = nowEpochMs,
            lastResetDate = LocalDate.now().toString(),
            enabled = true,
        )
        dao.upsertSchedule(RewireScheduleEntity.fromDomain(updated))
        refreshSnapshot(updated, nowEpochMs, RewireRepository.currentMinuteOfDay())
    }

    override suspend fun enableForDomain(
        domain: String,
        nowEpochMs: Long,
    ) {
        val clean = domain.trim().lowercase()
        val targetId = RewireRepository.domainTargetId(clean)
        val existing = dao.getScheduleById(targetId)?.toDomain()
        val updated = existing?.copy(enabled = true) ?: RewireSchedule(
            targetId = targetId,
            displayName = clean,
            packageName = null,
            domains = listOf(clean),
            phase = RewirePhase.PHASE_1,
            phaseStartedAtMs = nowEpochMs,
            lastResetDate = LocalDate.now().toString(),
            enabled = true,
        )
        dao.upsertSchedule(RewireScheduleEntity.fromDomain(updated))
        refreshSnapshot(updated, nowEpochMs, RewireRepository.currentMinuteOfDay())
    }

    override suspend fun disableTarget(targetId: String) {
        dao.deleteSchedule(targetId)
        dao.deleteSnapshot(targetId)
    }

    override suspend fun grantMindfulSession(
        targetId: String,
        intentionText: String,
        nowEpochMs: Long,
    ) {
        val current = dao.getScheduleById(targetId)?.toDomain() ?: return
        val updated = RewireStateMachine.grantMindfulSession(current, nowEpochMs)
        dao.upsertSchedule(RewireScheduleEntity.fromDomain(updated))
        if (intentionText.isNotBlank()) {
            dao.insertBypassLog(
                RewireBypassLogEntity(
                    targetId = targetId,
                    phaseLevel = current.phase.level,
                    reason = "mindful_session",
                    intentionText = intentionText.trim(),
                    isPass = false,
                    heldPhase48h = false,
                    timestampEpochMs = nowEpochMs,
                ),
            )
        }
        refreshSnapshot(updated, nowEpochMs, RewireRepository.currentMinuteOfDay())
    }

    override suspend fun consumePass(
        targetId: String,
        intentionText: String,
        nowEpochMs: Long,
    ) {
        val current = dao.getScheduleById(targetId)?.toDomain() ?: return
        val updated = RewireStateMachine.consumePass(current, nowEpochMs)
        dao.upsertSchedule(RewireScheduleEntity.fromDomain(updated))
        dao.insertBypassLog(
            RewireBypassLogEntity(
                targetId = targetId,
                phaseLevel = current.phase.level,
                reason = "limited_pass",
                intentionText = intentionText.trim(),
                isPass = true,
                heldPhase48h = false,
                timestampEpochMs = nowEpochMs,
            ),
        )
        refreshSnapshot(updated, nowEpochMs, RewireRepository.currentMinuteOfDay())
    }

    override suspend fun recordSlip(
        targetId: String,
        intentionText: String,
        hold48Hours: Boolean,
        nowEpochMs: Long,
    ) {
        val current = dao.getScheduleById(targetId)?.toDomain() ?: return
        val updated = RewireStateMachine.recordSlip(
            schedule = current,
            nowEpochMs = nowEpochMs,
            hold48Hours = hold48Hours,
        )
        dao.upsertSchedule(RewireScheduleEntity.fromDomain(updated))
        dao.insertBypassLog(
            RewireBypassLogEntity(
                targetId = targetId,
                phaseLevel = current.phase.level,
                reason = "slip_bypass",
                intentionText = intentionText.trim(),
                isPass = false,
                heldPhase48h = hold48Hours,
                timestampEpochMs = nowEpochMs,
            ),
        )
        refreshSnapshot(updated, nowEpochMs, RewireRepository.currentMinuteOfDay())
    }

    override suspend fun recordAppExit(
        packageName: String,
        nowEpochMs: Long,
    ) {
        val targetId = RewireRepository.appTargetId(packageName)
        val current = dao.getScheduleById(targetId)?.toDomain() ?: return
        val updated = RewireStateMachine.recordAppExit(current, nowEpochMs)
        dao.upsertSchedule(RewireScheduleEntity.fromDomain(updated))
        refreshSnapshot(updated, nowEpochMs, RewireRepository.currentMinuteOfDay())
    }

    override suspend fun runDailyPhaseEvaluation(
        nowEpochMs: Long,
        todayIsoDate: String,
        minuteOfDay: Int,
    ) {
        val all = dao.getAllSchedules().map { it.toDomain() }
        for (schedule in all) {
            val reset = RewireStateMachine.resetDailyCountersIfNeeded(schedule, todayIsoDate)
            val transitioned = RewireStateMachine.evaluatePhaseTransition(reset, nowEpochMs)
            if (transitioned != schedule) {
                dao.upsertSchedule(RewireScheduleEntity.fromDomain(transitioned))
            }
            refreshSnapshot(transitioned, nowEpochMs, minuteOfDay)
        }
    }

    private suspend fun refreshSnapshot(
        schedule: RewireSchedule,
        nowEpochMs: Long,
        minuteOfDay: Int,
    ) {
        val decision = if (!schedule.packageName.isNullOrBlank()) {
            PolicyEvaluator.evaluateAppSchedule(schedule, nowEpochMs, minuteOfDay)
        } else {
            PolicyEvaluator.evaluateDomainSchedule(schedule, nowEpochMs, minuteOfDay)
        }
        dao.upsertSnapshot(
            RewirePolicySnapshotEntity(
                targetId = schedule.targetId,
                stateName = decision.state.name,
                phaseLevel = decision.phase.level,
                reason = decision.reason,
                webFallbackUrl = decision.webFallbackUrl,
                updatedAtMs = nowEpochMs,
            ),
        )
    }
}
