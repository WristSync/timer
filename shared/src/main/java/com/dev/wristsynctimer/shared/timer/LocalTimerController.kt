package com.dev.wristsynctimer.shared.timer

import com.dev.wristsynctimer.shared.database.ActiveTimerDao
import com.dev.wristsynctimer.shared.database.ActiveTimerEntity
import com.dev.wristsynctimer.shared.database.TimerPresetEntity
import com.dev.wristsynctimer.shared.model.TimerStatus
import com.dev.wristsynctimer.shared.sync.NoOpTimerSyncPublisher
import com.dev.wristsynctimer.shared.sync.TimerActionPayload
import com.dev.wristsynctimer.shared.sync.TimerSyncPublisher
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

enum class RemoteActionApplyResult {
    APPLIED,
    IGNORED,
    NEEDS_SNAPSHOT_RECONCILIATION,
}

data class SnapshotReconcileResult(
    val mergedTimers: List<ActiveTimerEntity>,
    val localChanged: Boolean,
    val remoteWasBehind: Boolean,
    val prunedTombstoneCount: Int,
)

/**
 * Coordinates local timer state transitions in Room, exact alarm scheduling/cancellation,
 * ringing service handoffs, active timer notifications, boot/clock-change recovery, and
 * echo-loop-safe remote sync application.
 */
class LocalTimerController(
    private val activeTimerDao: ActiveTimerDao,
    private val deviceOrigin: String,
    private val alarmScheduler: TimerAlarmScheduler,
    private val ringingController: TimerRingingController,
    private val notificationBridge: TimerNotificationBridge,
    private val conflictResolver: TimerConflictResolver = TimerConflictResolver(),
    private val clock: () -> Long = System::currentTimeMillis,
    private val syncPublisher: TimerSyncPublisher = NoOpTimerSyncPublisher,
) {
    private val mutex = Mutex()

    fun observeActiveTimers(): Flow<List<ActiveTimerEntity>> =
        activeTimerDao.observeActiveTimers()

    fun observeRecentTimers(
        limit: Int = ActiveTimerDao.DEFAULT_RECENT_TIMERS_LIMIT,
    ): Flow<List<ActiveTimerEntity>> = activeTimerDao.observeRecentTimers(limit)

    suspend fun getActiveTimers(): List<ActiveTimerEntity> =
        activeTimerDao.getActiveTimers()

    suspend fun startTimer(
        label: String,
        durationMs: Long,
        presetId: String? = null,
        soundId: String? = null,
    ): ActiveTimerEntity {
        val (entity, action) = mutex.withLock {
            require(durationMs > 0L) { "durationMs must be positive, got $durationMs" }
            val now = clock()
            val endTimeEpochMs = now + durationMs
            val created = ActiveTimerEntity(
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
            activeTimerDao.upsert(created)
            alarmScheduler.scheduleTimerAlarm(created.timerId, endTimeEpochMs)
            syncNotificationsLocked()
            val startAction = TimerActionPayload.Start(
                timerId = created.timerId,
                presetId = created.presetId,
                label = created.label,
                originalDurationMs = created.originalDurationMs,
                endTimeEpochMs = endTimeEpochMs,
                soundId = created.soundId,
                originDevice = deviceOrigin,
                sentAtEpochMs = now,
            )
            created to startAction
        }
        syncPublisher.publishLocalAction(action)
        return entity
    }

    suspend fun startPreset(preset: TimerPresetEntity): ActiveTimerEntity = startTimer(
        label = preset.label,
        durationMs = preset.durationMs,
        presetId = preset.presetId,
        soundId = preset.soundId,
    )

    suspend fun pauseTimer(timerId: String): ActiveTimerEntity? {
        val result = mutex.withLock {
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
            val pauseAction = TimerActionPayload.Pause(
                timerId = paused.timerId,
                remainingMs = paused.remainingMs,
                originDevice = deviceOrigin,
                sentAtEpochMs = now,
            )
            paused to pauseAction
        } ?: return null
        syncPublisher.publishLocalAction(result.second)
        return result.first
    }

    suspend fun resumeTimer(timerId: String): ActiveTimerEntity? {
        val result = mutex.withLock {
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
                val resumeAction = TimerActionPayload.Resume(
                    timerId = ringing.timerId,
                    remainingMs = 0L,
                    endTimeEpochMs = now,
                    originDevice = deviceOrigin,
                    sentAtEpochMs = now,
                )
                return@withLock ringing to resumeAction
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
            val resumeAction = TimerActionPayload.Resume(
                timerId = resumed.timerId,
                remainingMs = resumed.remainingMs,
                endTimeEpochMs = endTimeEpochMs,
                originDevice = deviceOrigin,
                sentAtEpochMs = now,
            )
            resumed to resumeAction
        } ?: return null
        syncPublisher.publishLocalAction(result.second)
        return result.first
    }

    suspend fun restartTimer(timerId: String): TimerConflictResolver.RestartResult? {
        val outcome = mutex.withLock {
            val existing = activeTimerDao.getById(timerId) ?: return@withLock null
            if (existing.status.isTerminal) return@withLock null

            val now = clock()
            val restartResult = conflictResolver.createRestartTransition(
                previousTimer = existing,
                restartedAtEpochMs = now,
                originDevice = deviceOrigin,
            )
            alarmScheduler.cancelTimerAlarm(existing.timerId)
            activeTimerDao.upsertAll(
                listOf(restartResult.terminatedPrevious, restartResult.restartedTimer),
            )
            val newEndTime = requireNotNull(restartResult.restartedTimer.endTimeEpochMs)
            alarmScheduler.scheduleTimerAlarm(restartResult.restartedTimer.timerId, newEndTime)
            val activeTimers = activeTimerDao.getActiveTimers()
            reconcileRingingLocked(
                activeTimers = activeTimers,
                wasRinging = existing.status == TimerStatus.RINGING,
            )
            notificationBridge.syncActiveTimerNotifications(activeTimers)
            val restartAction = TimerActionPayload.Restart(
                timerId = existing.timerId,
                newTimerId = restartResult.restartedTimer.timerId,
                presetId = restartResult.restartedTimer.presetId,
                label = restartResult.restartedTimer.label,
                originalDurationMs = restartResult.restartedTimer.originalDurationMs,
                endTimeEpochMs = newEndTime,
                soundId = restartResult.restartedTimer.soundId,
                previousTerminalStatus = restartResult.terminatedPrevious.status,
                originDevice = deviceOrigin,
                sentAtEpochMs = now,
            )
            restartResult to restartAction
        } ?: return null
        syncPublisher.publishLocalAction(outcome.second)
        return outcome.first
    }

    suspend fun dismissTimer(
        timerId: String,
        terminalStatus: TimerStatus = TimerStatus.DISMISSED,
    ): ActiveTimerEntity? {
        val outcome = mutex.withLock {
            require(terminalStatus.isTerminal) {
                "terminalStatus must be DISMISSED or CANCELLED, got $terminalStatus"
            }

            alarmScheduler.cancelTimerAlarm(timerId)
            val existing = activeTimerDao.getById(timerId) ?: return@withLock null
            if (existing.status.isTerminal) return@withLock existing to null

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
            val dismissAction = TimerActionPayload.Dismiss(
                timerId = dismissed.timerId,
                terminalStatus = dismissed.status,
                originDevice = deviceOrigin,
                sentAtEpochMs = now,
            )
            dismissed to dismissAction
        } ?: return null
        outcome.second?.let { syncPublisher.publishLocalAction(it) }
        return outcome.first
    }

    suspend fun dismissAllRingingTimers(): List<ActiveTimerEntity> {
        val outcome = mutex.withLock {
            val activeTimers = activeTimerDao.getActiveTimers()
            val ringingTimers = activeTimers.filter { it.status == TimerStatus.RINGING }
            if (ringingTimers.isEmpty()) {
                ringingController.stopRinging()
                notificationBridge.syncActiveTimerNotifications(activeTimers)
                return@withLock emptyList()
            }

            val now = clock()
            val dismissedPairs = ringingTimers.map { ringing ->
                alarmScheduler.cancelTimerAlarm(ringing.timerId)
                val dismissed = ringing.copy(
                    remainingMs = 0L,
                    endTimeEpochMs = null,
                    status = TimerStatus.DISMISSED,
                    updatedAtEpochMs = now,
                )
                val dismissAction = TimerActionPayload.Dismiss(
                    timerId = dismissed.timerId,
                    terminalStatus = TimerStatus.DISMISSED,
                    originDevice = deviceOrigin,
                    sentAtEpochMs = now,
                )
                dismissed to dismissAction
            }
            activeTimerDao.upsertAll(dismissedPairs.map { it.first })
            val remainingActive = activeTimerDao.getActiveTimers()
            ringingController.stopRinging()
            notificationBridge.syncActiveTimerNotifications(remainingActive)
            dismissedPairs
        }
        for ((_, dismissAction) in outcome) {
            syncPublisher.publishLocalAction(dismissAction)
        }
        return outcome.map { it.first }
    }

    suspend fun onTimerExpired(timerId: String): TimerExpirationOutcome {
        val (outcome, shouldPublishSnapshot) = mutex.withLock {
            val existing = activeTimerDao.getById(timerId)
                ?: return@withLock TimerExpirationOutcome.Ignored to false
            if (existing.status.isTerminal || existing.status == TimerStatus.PAUSED) {
                return@withLock TimerExpirationOutcome.Ignored to false
            }

            if (existing.status == TimerStatus.RINGING) {
                val activeTimers = activeTimerDao.getActiveTimers()
                val ringingCount = activeTimers
                    .count { it.status == TimerStatus.RINGING }
                    .coerceAtLeast(1)
                ringingController.startRinging(existing, ringingCount)
                notificationBridge.syncActiveTimerNotifications(activeTimers)
                return@withLock TimerExpirationOutcome.StartedRinging(existing) to false
            }

            val now = clock()
            val endTime = existing.endTimeEpochMs
            if (endTime != null && endTime > now + EARLY_EXPIRATION_TOLERANCE_MS) {
                alarmScheduler.scheduleTimerAlarm(existing.timerId, endTime)
                return@withLock TimerExpirationOutcome.Rescheduled(existing) to false
            }

            val ringing = existing.copy(
                remainingMs = 0L,
                endTimeEpochMs = null,
                status = TimerStatus.RINGING,
                updatedAtEpochMs = now,
            )
            activeTimerDao.upsert(ringing)
            val activeTimers = activeTimerDao.getActiveTimers()
            val ringingCount = activeTimers
                .count { it.status == TimerStatus.RINGING }
                .coerceAtLeast(1)
            ringingController.startRinging(ringing, ringingCount)
            notificationBridge.syncActiveTimerNotifications(activeTimers)
            TimerExpirationOutcome.StartedRinging(ringing) to true
        }
        if (shouldPublishSnapshot) {
            syncPublisher.publishStateSnapshot(force = false)
        }
        return outcome
    }

    suspend fun recoverAfterBootOrClockChange(isBootCompleted: Boolean): TimerRecoveryOutcome {
        val (outcome, shouldPublishSnapshot) = mutex.withLock {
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

            val recoveryOutcome = TimerRecoveryOutcome(
                scheduledCount = plan.timersToSchedule.size,
                expiredTriggeredCount = plan.expiredTimersToRing.size,
                totalRingingCount = totalRingingCount,
                primaryRingingTimerId = primaryRinging?.timerId,
                prunedTombstoneCount = prunedCount,
            )
            recoveryOutcome to (plan.timersToPersist.isNotEmpty() || prunedCount > 0)
        }
        if (shouldPublishSnapshot) {
            syncPublisher.publishStateSnapshot(force = false)
        }
        return outcome
    }

    /**
     * Applies an incoming remote `/timer/action` payload to Room, `AlarmManager`, ringing state,
     * and notifications without re-broadcasting to [syncPublisher] (echo-loop prevention).
     */
    suspend fun applyRemoteAction(payload: TimerActionPayload): RemoteActionApplyResult =
        mutex.withLock {
            when (payload) {
                is TimerActionPayload.Start -> applyRemoteStartLocked(payload)
                is TimerActionPayload.Pause -> applyRemotePauseLocked(payload)
                is TimerActionPayload.Resume -> applyRemoteResumeLocked(payload)
                is TimerActionPayload.Restart -> applyRemoteRestartLocked(payload)
                is TimerActionPayload.Dismiss -> applyRemoteDismissLocked(payload)
            }
        }

    /**
     * Reconciles local Room timers against an incoming remote `/timer/state` snapshot using
     * [TimerConflictResolver], then aligns `AlarmManager`, `RingingService`, and notifications
     * without re-broadcasting to [syncPublisher].
     */
    suspend fun reconcileRemoteSnapshot(
        remoteTimers: List<ActiveTimerEntity>,
    ): SnapshotReconcileResult = mutex.withLock {
        val now = clock()
        val localAll = activeTimerDao.getAllIncludingTombstones()
        val localById = localAll.associateBy { it.timerId }
        val previouslyRingingIds = localAll
            .filter { it.status == TimerStatus.RINGING }
            .mapTo(mutableSetOf()) { it.timerId }

        val merged = conflictResolver.mergeTimers(
            localTimers = localAll,
            remoteTimers = remoteTimers,
            nowEpochMs = now,
        )
        val plan = TimerRecoveryPlanner.plan(merged, now)
        val finalById = LinkedHashMap<String, ActiveTimerEntity>(merged.size)
        for (timer in merged) {
            finalById[timer.timerId] = timer
        }
        for (updated in plan.timersToPersist) {
            finalById[updated.timerId] = updated
        }

        val prunedCount = activeTimerDao.pruneExpiredTombstones(
            conflictResolver.tombstoneCutoffEpochMs(now),
        )
        val changedRows = finalById.values.filter { localById[it.timerId] != it }
        if (changedRows.isNotEmpty()) {
            activeTimerDao.upsertAll(changedRows)
        }

        val allIds = localById.keys + finalById.keys
        for (id in allIds) {
            val old = localById[id]
            val new = finalById[id]
            if (new == null || new.status != TimerStatus.RUNNING || new.endTimeEpochMs == null) {
                if (old?.status == TimerStatus.RUNNING || new?.status?.isTerminal == true) {
                    alarmScheduler.cancelTimerAlarm(id)
                }
            } else if (old?.status != TimerStatus.RUNNING || old.endTimeEpochMs != new.endTimeEpochMs) {
                alarmScheduler.scheduleTimerAlarm(id, new.endTimeEpochMs)
            }
        }

        val activeTimers = activeTimerDao.getActiveTimers()
        val nowRinging = activeTimers.filter { it.status == TimerStatus.RINGING }
        val newlyRinging = nowRinging.filter { it.timerId !in previouslyRingingIds }
        val anyStoppedRinging = previouslyRingingIds.any { prevId ->
            nowRinging.none { it.timerId == prevId }
        }
        when {
            nowRinging.isEmpty() && previouslyRingingIds.isNotEmpty() ->
                ringingController.stopRinging()
            newlyRinging.isNotEmpty() -> {
                val primary = TimerRecoveryPlanner.selectPrimaryRingingTimer(newlyRinging)
                    ?: TimerRecoveryPlanner.selectPrimaryRingingTimer(nowRinging)
                    ?: nowRinging.first()
                ringingController.startRingingAfterRecovery(
                    primaryTimer = primary,
                    totalRingingCount = nowRinging.size,
                    isBootCompleted = false,
                )
            }
            anyStoppedRinging && nowRinging.isNotEmpty() -> {
                val primary = TimerRecoveryPlanner.selectPrimaryRingingTimer(nowRinging)
                    ?: nowRinging.first()
                ringingController.updateRinging(primary, nowRinging.size)
            }
        }

        notificationBridge.syncActiveTimerNotifications(activeTimers)

        val remoteEffectiveById = conflictResolver
            .mergeTimers(emptyList(), remoteTimers, now)
            .associateBy { it.timerId }
        val remoteWasBehind = finalById != remoteEffectiveById
        val localChanged = changedRows.isNotEmpty() || prunedCount > 0

        SnapshotReconcileResult(
            mergedTimers = finalById.values.toList(),
            localChanged = localChanged,
            remoteWasBehind = remoteWasBehind,
            prunedTombstoneCount = prunedCount,
        )
    }

    suspend fun pruneExpiredTombstones(): Int = mutex.withLock {
        activeTimerDao.pruneExpiredTombstones(conflictResolver.tombstoneCutoffEpochMs(clock()))
    }

    private suspend fun applyRemoteStartLocked(
        payload: TimerActionPayload.Start,
    ): RemoteActionApplyResult {
        if (payload.originalDurationMs <= 0L) return RemoteActionApplyResult.IGNORED
        val rawCandidate = ActiveTimerEntity(
            timerId = payload.timerId,
            presetId = payload.presetId,
            label = payload.label,
            originalDurationMs = payload.originalDurationMs,
            remainingMs = payload.originalDurationMs,
            endTimeEpochMs = payload.endTimeEpochMs,
            status = TimerStatus.RUNNING,
            soundId = payload.soundId,
            originDevice = payload.originDevice,
            updatedAtEpochMs = payload.sentAtEpochMs,
        )
        val existing = activeTimerDao.getById(payload.timerId)
        val winner = conflictResolver.resolveIncoming(existing, rawCandidate)
        if (winner != rawCandidate || winner == existing) return RemoteActionApplyResult.IGNORED

        val now = clock()
        if (payload.endTimeEpochMs <= now) {
            val ringing = rawCandidate.copy(
                remainingMs = 0L,
                endTimeEpochMs = null,
                status = TimerStatus.RINGING,
                updatedAtEpochMs = now,
            )
            alarmScheduler.cancelTimerAlarm(payload.timerId)
            activeTimerDao.upsert(ringing)
            val activeTimers = activeTimerDao.getActiveTimers()
            val ringingCount = activeTimers
                .count { it.status == TimerStatus.RINGING }
                .coerceAtLeast(1)
            ringingController.startRingingAfterRecovery(
                primaryTimer = ringing,
                totalRingingCount = ringingCount,
                isBootCompleted = false,
            )
            notificationBridge.syncActiveTimerNotifications(activeTimers)
        } else {
            activeTimerDao.upsert(rawCandidate)
            alarmScheduler.scheduleTimerAlarm(rawCandidate.timerId, payload.endTimeEpochMs)
            val activeTimers = activeTimerDao.getActiveTimers()
            reconcileRingingLocked(
                activeTimers = activeTimers,
                wasRinging = existing?.status == TimerStatus.RINGING,
            )
            notificationBridge.syncActiveTimerNotifications(activeTimers)
        }
        return RemoteActionApplyResult.APPLIED
    }

    private suspend fun applyRemotePauseLocked(
        payload: TimerActionPayload.Pause,
    ): RemoteActionApplyResult {
        val existing = activeTimerDao.getById(payload.timerId)
            ?: return RemoteActionApplyResult.NEEDS_SNAPSHOT_RECONCILIATION
        val candidate = existing.copy(
            remainingMs = payload.remainingMs.coerceAtLeast(0L),
            endTimeEpochMs = null,
            status = TimerStatus.PAUSED,
            updatedAtEpochMs = payload.sentAtEpochMs,
        )
        val winner = conflictResolver.resolve(existing, candidate)
        if (winner != candidate || winner == existing) return RemoteActionApplyResult.IGNORED

        alarmScheduler.cancelTimerAlarm(payload.timerId)
        activeTimerDao.upsert(candidate)
        val activeTimers = activeTimerDao.getActiveTimers()
        reconcileRingingLocked(
            activeTimers = activeTimers,
            wasRinging = existing.status == TimerStatus.RINGING,
        )
        notificationBridge.syncActiveTimerNotifications(activeTimers)
        return RemoteActionApplyResult.APPLIED
    }

    private suspend fun applyRemoteResumeLocked(
        payload: TimerActionPayload.Resume,
    ): RemoteActionApplyResult {
        val existing = activeTimerDao.getById(payload.timerId)
            ?: return RemoteActionApplyResult.NEEDS_SNAPSHOT_RECONCILIATION
        val candidate = existing.copy(
            remainingMs = payload.remainingMs.coerceAtLeast(0L),
            endTimeEpochMs = payload.endTimeEpochMs,
            status = TimerStatus.RUNNING,
            updatedAtEpochMs = payload.sentAtEpochMs,
        )
        val winner = conflictResolver.resolve(existing, candidate)
        if (winner != candidate || winner == existing) return RemoteActionApplyResult.IGNORED

        val now = clock()
        if (payload.remainingMs <= 0L || payload.endTimeEpochMs <= now) {
            val ringing = candidate.copy(
                remainingMs = 0L,
                endTimeEpochMs = null,
                status = TimerStatus.RINGING,
                updatedAtEpochMs = now,
            )
            alarmScheduler.cancelTimerAlarm(payload.timerId)
            activeTimerDao.upsert(ringing)
            val activeTimers = activeTimerDao.getActiveTimers()
            val ringingCount = activeTimers
                .count { it.status == TimerStatus.RINGING }
                .coerceAtLeast(1)
            ringingController.startRingingAfterRecovery(
                primaryTimer = ringing,
                totalRingingCount = ringingCount,
                isBootCompleted = false,
            )
            notificationBridge.syncActiveTimerNotifications(activeTimers)
        } else {
            activeTimerDao.upsert(candidate)
            alarmScheduler.scheduleTimerAlarm(candidate.timerId, payload.endTimeEpochMs)
            val activeTimers = activeTimerDao.getActiveTimers()
            reconcileRingingLocked(
                activeTimers = activeTimers,
                wasRinging = existing.status == TimerStatus.RINGING,
            )
            notificationBridge.syncActiveTimerNotifications(activeTimers)
        }
        return RemoteActionApplyResult.APPLIED
    }

    private suspend fun applyRemoteRestartLocked(
        payload: TimerActionPayload.Restart,
    ): RemoteActionApplyResult {
        if (payload.originalDurationMs <= 0L) return RemoteActionApplyResult.IGNORED

        val existingOld = activeTimerDao.getById(payload.timerId)
        val oldCandidate = existingOld?.copy(
            remainingMs = 0L,
            endTimeEpochMs = null,
            status = payload.previousTerminalStatus,
            updatedAtEpochMs = payload.sentAtEpochMs,
        ) ?: ActiveTimerEntity(
            timerId = payload.timerId,
            presetId = payload.presetId,
            label = payload.label,
            originalDurationMs = payload.originalDurationMs,
            remainingMs = 0L,
            endTimeEpochMs = null,
            status = payload.previousTerminalStatus,
            soundId = payload.soundId,
            originDevice = payload.originDevice,
            updatedAtEpochMs = payload.sentAtEpochMs,
        )
        val resolvedOld = conflictResolver.resolveIncoming(existingOld, oldCandidate)

        val existingNew = activeTimerDao.getById(payload.newTimerId)
        val newCandidate = ActiveTimerEntity(
            timerId = payload.newTimerId,
            presetId = payload.presetId,
            label = payload.label,
            originalDurationMs = payload.originalDurationMs,
            remainingMs = payload.originalDurationMs,
            endTimeEpochMs = payload.endTimeEpochMs,
            status = TimerStatus.RUNNING,
            soundId = payload.soundId,
            originDevice = payload.originDevice,
            updatedAtEpochMs = payload.sentAtEpochMs,
        )
        val resolvedNewRaw = conflictResolver.resolveIncoming(existingNew, newCandidate)
        val now = clock()
        val resolvedNew = if (
            resolvedNewRaw == newCandidate &&
            resolvedNewRaw != existingNew &&
            payload.endTimeEpochMs <= now
        ) {
            newCandidate.copy(
                remainingMs = 0L,
                endTimeEpochMs = null,
                status = TimerStatus.RINGING,
                updatedAtEpochMs = now,
            )
        } else {
            resolvedNewRaw
        }

        val oldChanged = resolvedOld != existingOld
        val newChanged = resolvedNew != existingNew
        if (!oldChanged && !newChanged) return RemoteActionApplyResult.IGNORED

        if (resolvedOld.status.isTerminal) {
            alarmScheduler.cancelTimerAlarm(payload.timerId)
        }

        val rowsToUpsert = buildList(2) {
            if (oldChanged) add(resolvedOld)
            if (newChanged) add(resolvedNew)
        }
        activeTimerDao.upsertAll(rowsToUpsert)

        if (newChanged) {
            val newEndTime = resolvedNew.endTimeEpochMs
            if (resolvedNew.status == TimerStatus.RUNNING && newEndTime != null) {
                alarmScheduler.scheduleTimerAlarm(payload.newTimerId, newEndTime)
            } else {
                alarmScheduler.cancelTimerAlarm(payload.newTimerId)
            }
        }

        val activeTimers = activeTimerDao.getActiveTimers()
        if (newChanged && resolvedNew.status == TimerStatus.RINGING) {
            val ringingCount = activeTimers
                .count { it.status == TimerStatus.RINGING }
                .coerceAtLeast(1)
            ringingController.startRingingAfterRecovery(
                primaryTimer = resolvedNew,
                totalRingingCount = ringingCount,
                isBootCompleted = false,
            )
        } else if (existingOld?.status == TimerStatus.RINGING && resolvedOld.status.isTerminal) {
            reconcileRingingLocked(activeTimers = activeTimers, wasRinging = true)
        }
        notificationBridge.syncActiveTimerNotifications(activeTimers)
        return RemoteActionApplyResult.APPLIED
    }

    private suspend fun applyRemoteDismissLocked(
        payload: TimerActionPayload.Dismiss,
    ): RemoteActionApplyResult {
        alarmScheduler.cancelTimerAlarm(payload.timerId)
        val existing = activeTimerDao.getById(payload.timerId)
        val candidate = existing?.copy(
            remainingMs = 0L,
            endTimeEpochMs = null,
            status = payload.terminalStatus,
            updatedAtEpochMs = payload.sentAtEpochMs,
        ) ?: ActiveTimerEntity(
            timerId = payload.timerId,
            presetId = null,
            label = "",
            originalDurationMs = 0L,
            remainingMs = 0L,
            endTimeEpochMs = null,
            status = payload.terminalStatus,
            soundId = null,
            originDevice = payload.originDevice,
            updatedAtEpochMs = payload.sentAtEpochMs,
        )
        val winner = conflictResolver.resolveIncoming(existing, candidate)
        if (winner == existing) return RemoteActionApplyResult.IGNORED

        activeTimerDao.upsert(winner)
        val activeTimers = activeTimerDao.getActiveTimers()
        reconcileRingingLocked(
            activeTimers = activeTimers,
            wasRinging = existing?.status == TimerStatus.RINGING,
        )
        notificationBridge.syncActiveTimerNotifications(activeTimers)
        return RemoteActionApplyResult.APPLIED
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
