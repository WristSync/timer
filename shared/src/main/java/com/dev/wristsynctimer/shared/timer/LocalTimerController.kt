package com.dev.wristsynctimer.shared.timer

import com.dev.wristsynctimer.shared.database.ActiveTimerDao
import com.dev.wristsynctimer.shared.database.ActiveTimerEntity
import com.dev.wristsynctimer.shared.database.TimerPresetEntity
import com.dev.wristsynctimer.shared.model.TimerStatus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

interface TimerRingingController {
    fun startRinging(timer: ActiveTimerEntity, totalRingingCount: Int)
    fun updateRinging(primaryTimer: ActiveTimerEntity, totalRingingCount: Int)
    fun startRingingAfterRecovery(
        primaryTimer: ActiveTimerEntity,
        totalRingingCount: Int,
        isBootCompleted: Boolean,
    )
    fun stopRinging()
}

interface TimerNotificationBridge {
    fun syncActiveTimerNotifications(activeTimers: List<ActiveTimerEntity>)
}

sealed interface TimerExpirationOutcome {
    data class StartedRinging(val timer: ActiveTimerEntity) : TimerExpirationOutcome
    data class Rescheduled(val timer: ActiveTimerEntity) : TimerExpirationOutcome
    data object Ignored : TimerExpirationOutcome
}

data class TimerRecoveryOutcome(
    val scheduledCount: Int,
    val expiredTriggeredCount: Int,
    val totalRingingCount: Int,
    val primaryRingingTimerId: String?,
    val prunedTombstoneCount: Int,
)

/**
 * Coordinates local timer state transitions in Room, exact alarm scheduling/cancellation,
 * ringing service handoffs, active timer notifications, and boot/clock-change recovery.
 */
class LocalTimerController(
    private val activeTimerDao: ActiveTimerDao,
    private val deviceOrigin: String,
    private val alarmScheduler: TimerAlarmScheduler,
    private val ringingController: TimerRingingController,
    private val notificationBridge: TimerNotificationBridge,
    private val conflictResolver: TimerConflictResolver = TimerConflictResolver(),
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val mutex = Mutex()

    fun observeActiveTimers(): Flow<List<ActiveTimerEntity>> =
        activeTimerDao.observeActiveTimers()

    suspend fun getActiveTimers(): List<ActiveTimerEntity> =
        activeTimerDao.getActiveTimers()

    suspend fun startTimer(
        label: String,
        durationMs: Long,
        presetId: String? = null,
        soundId: String? = null,
    ): ActiveTimerEntity = mutex.withLock {
        require(durationMs > 0L) { "durationMs must be positive, got $durationMs" }
        val now = clock()
        val endTimeEpochMs = now + durationMs
        val entity = ActiveTimerEntity(
            timerId = conflictResolver.generateTimerId(),
            presetId = presetId,
            label = label,
            originalDurationMs = durationMs,
            remainingMs = durationMs,
            endTimeEpochMs = endTimeEpochMs,
            status = TimerStatus.RUNNING,
            soundId = soundId,
            originDevice = deviceOrigin,
            updatedAtEpochMs = now,
        )
        activeTimerDao.upsert(entity)
        alarmScheduler.scheduleTimerAlarm(entity.timerId, endTimeEpochMs)
        syncNotificationsLocked()
        entity
    }

    suspend fun startPreset(preset: TimerPresetEntity): ActiveTimerEntity = startTimer(
        label = preset.label,
        durationMs = preset.durationMs,
        presetId = preset.presetId,
        soundId = preset.soundId,
    )

    suspend fun pauseTimer(timerId: String): ActiveTimerEntity? = mutex.withLock {
        val existing = activeTimerDao.getById(timerId) ?: return@withLock null
        if (existing.status != TimerStatus.RUNNING) return@withLock null

        val now = clock()
        val endTime = existing.endTimeEpochMs ?: (now + existing.remainingMs)
        val remainingMs = (endTime - now).coerceAtLeast(0L)
        val paused = existing.copy(
            remainingMs = remainingMs,
            endTimeEpochMs = null,
            status = TimerStatus.PAUSED,
            updatedAtEpochMs = now,
        )
        alarmScheduler.cancelTimerAlarm(timerId)
        activeTimerDao.upsert(paused)
        syncNotificationsLocked()
        paused
    }

    suspend fun resumeTimer(timerId: String): ActiveTimerEntity? = mutex.withLock {
        val existing = activeTimerDao.getById(timerId) ?: return@withLock null
        if (existing.status != TimerStatus.PAUSED) return@withLock null

        val now = clock()
        if (existing.remainingMs <= 0L) {
            val ringing = existing.copy(
                remainingMs = 0L,
                endTimeEpochMs = null,
                status = TimerStatus.RINGING,
                updatedAtEpochMs = now,
            )
            activeTimerDao.upsert(ringing)
            val ringingCount = countRingingTimersLocked()
            ringingController.startRinging(ringing, ringingCount)
            syncNotificationsLocked()
            return@withLock ringing
        }

        val endTimeEpochMs = now + existing.remainingMs
        val resumed = existing.copy(
            endTimeEpochMs = endTimeEpochMs,
            status = TimerStatus.RUNNING,
            updatedAtEpochMs = now,
        )
        activeTimerDao.upsert(resumed)
        alarmScheduler.scheduleTimerAlarm(resumed.timerId, endTimeEpochMs)
        syncNotificationsLocked()
        resumed
    }

    suspend fun restartTimer(timerId: String): TimerConflictResolver.RestartResult? = mutex.withLock {
        val existing = activeTimerDao.getById(timerId) ?: return@withLock null
        if (existing.status.isTerminal) return@withLock null

        val now = clock()
        val result = conflictResolver.createRestartTransition(
            previousTimer = existing,
            restartedAtEpochMs = now,
            originDevice = deviceOrigin,
        )
        alarmScheduler.cancelTimerAlarm(existing.timerId)
        activeTimerDao.upsertAll(listOf(result.terminatedPrevious, result.restartedTimer))
        val newEndTime = requireNotNull(result.restartedTimer.endTimeEpochMs)
        alarmScheduler.scheduleTimerAlarm(result.restartedTimer.timerId, newEndTime)
        val activeTimers = activeTimerDao.getActiveTimers()
        reconcileRingingLocked(
            activeTimers = activeTimers,
            wasRinging = existing.status == TimerStatus.RINGING,
        )
        notificationBridge.syncActiveTimerNotifications(activeTimers)
        result
    }

    suspend fun dismissTimer(
        timerId: String,
        terminalStatus: TimerStatus = TimerStatus.DISMISSED,
    ): ActiveTimerEntity? = mutex.withLock {
        require(terminalStatus.isTerminal) {
            "terminalStatus must be DISMISSED or CANCELLED, got $terminalStatus"
        }

        alarmScheduler.cancelTimerAlarm(timerId)
        val existing = activeTimerDao.getById(timerId) ?: return@withLock null
        if (existing.status.isTerminal) return@withLock existing

        val now = clock()
        val dismissed = existing.copy(
            remainingMs = 0L,
            endTimeEpochMs = null,
            status = terminalStatus,
            updatedAtEpochMs = now,
        )
        activeTimerDao.upsert(dismissed)
        val activeTimers = activeTimerDao.getActiveTimers()
        reconcileRingingLocked(
            activeTimers = activeTimers,
            wasRinging = existing.status == TimerStatus.RINGING,
        )
        notificationBridge.syncActiveTimerNotifications(activeTimers)
        dismissed
    }

    suspend fun onTimerExpired(timerId: String): TimerExpirationOutcome = mutex.withLock {
        val existing = activeTimerDao.getById(timerId)
            ?: return@withLock TimerExpirationOutcome.Ignored
        if (existing.status.isTerminal || existing.status == TimerStatus.PAUSED) {
            return@withLock TimerExpirationOutcome.Ignored
        }

        if (existing.status == TimerStatus.RINGING) {
            val activeTimers = activeTimerDao.getActiveTimers()
            val ringingCount = activeTimers.count { it.status == TimerStatus.RINGING }.coerceAtLeast(1)
            ringingController.startRinging(existing, ringingCount)
            notificationBridge.syncActiveTimerNotifications(activeTimers)
            return@withLock TimerExpirationOutcome.StartedRinging(existing)
        }

        val now = clock()
        val endTime = existing.endTimeEpochMs
        if (endTime != null && endTime > now + EARLY_EXPIRATION_TOLERANCE_MS) {
            alarmScheduler.scheduleTimerAlarm(existing.timerId, endTime)
            return@withLock TimerExpirationOutcome.Rescheduled(existing)
        }

        val ringing = existing.copy(
            remainingMs = 0L,
            endTimeEpochMs = null,
            status = TimerStatus.RINGING,
            updatedAtEpochMs = now,
        )
        activeTimerDao.upsert(ringing)
        val activeTimers = activeTimerDao.getActiveTimers()
        val ringingCount = activeTimers.count { it.status == TimerStatus.RINGING }.coerceAtLeast(1)
        ringingController.startRinging(ringing, ringingCount)
        notificationBridge.syncActiveTimerNotifications(activeTimers)
        TimerExpirationOutcome.StartedRinging(ringing)
    }

    suspend fun recoverAfterBootOrClockChange(isBootCompleted: Boolean): TimerRecoveryOutcome =
        mutex.withLock {
            val now = clock()
            val prunedCount = activeTimerDao.pruneExpiredTombstones(
                conflictResolver.tombstoneCutoffEpochMs(now),
            )
            val plan = TimerRecoveryPlanner.plan(activeTimerDao.getActiveTimers(), now)

            if (plan.timersToPersist.isNotEmpty()) {
                activeTimerDao.upsertAll(plan.timersToPersist)
            }

            for (timer in plan.timersToSchedule) {
                val endTime = timer.endTimeEpochMs ?: continue
                alarmScheduler.scheduleTimerAlarm(timer.timerId, endTime)
            }

            val primaryRinging = plan.primaryRingingTimer
            val totalRingingCount = plan.allRingingTimers.size
            if (primaryRinging != null) {
                ringingController.startRingingAfterRecovery(
                    primaryTimer = primaryRinging,
                    totalRingingCount = totalRingingCount,
                    isBootCompleted = isBootCompleted,
                )
            } else {
                ringingController.stopRinging()
            }

            val updatedActiveTimers = activeTimerDao.getActiveTimers()
            notificationBridge.syncActiveTimerNotifications(updatedActiveTimers)

            TimerRecoveryOutcome(
                scheduledCount = plan.timersToSchedule.size,
                expiredTriggeredCount = plan.expiredTimersToRing.size,
                totalRingingCount = totalRingingCount,
                primaryRingingTimerId = primaryRinging?.timerId,
                prunedTombstoneCount = prunedCount,
            )
        }

    suspend fun pruneExpiredTombstones(): Int = mutex.withLock {
        activeTimerDao.pruneExpiredTombstones(conflictResolver.tombstoneCutoffEpochMs(clock()))
    }

    private suspend fun countRingingTimersLocked(): Int =
        activeTimerDao.getActiveTimers().count { it.status == TimerStatus.RINGING }.coerceAtLeast(1)

    private fun reconcileRingingLocked(
        activeTimers: List<ActiveTimerEntity>,
        wasRinging: Boolean,
    ) {
        if (!wasRinging) return
        val ringingTimers = activeTimers.filter { it.status == TimerStatus.RINGING }
        if (ringingTimers.isEmpty()) {
            ringingController.stopRinging()
        } else {
            val primary = TimerRecoveryPlanner.selectPrimaryRingingTimer(ringingTimers)
                ?: ringingTimers.first()
            ringingController.updateRinging(primary, ringingTimers.size)
        }
    }

    private suspend fun syncNotificationsLocked() {
        notificationBridge.syncActiveTimerNotifications(activeTimerDao.getActiveTimers())
    }

    companion object {
        const val EARLY_EXPIRATION_TOLERANCE_MS: Long = 1_500L
    }
}
