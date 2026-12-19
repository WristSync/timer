package com.dev.wristsynctimer.shared.timer

import com.dev.wristsynctimer.shared.database.ActiveTimerEntity
import com.dev.wristsynctimer.shared.model.DeviceOrigin
import com.dev.wristsynctimer.shared.model.TimerStatus
import java.util.UUID

/**
 * Pure Kotlin conflict-resolution and timer-lifecycle helper enforcing Section 3.3 of `PLAN.md`:
 * - Same `timerId`: terminal states (`DISMISSED`, `CANCELLED`) always beat active states
 *   (`RUNNING`, `PAUSED`, `RINGING`), regardless of `updatedAtEpochMs`.
 * - Otherwise, the newer `updatedAtEpochMs` wins (with a commutative, deterministic tie-breaker).
 * - New timers and `RESTART` actions always allocate a fresh UUID so restarted instances never
 *   collide with dismissed/cancelled tombstones.
 * - Tombstones remain retained for 48 hours before becoming eligible for pruning.
 */
class TimerConflictResolver(
    private val uuidProvider: () -> String = { UUID.randomUUID().toString() },
) {
    data class RestartResult(
        val terminatedPrevious: ActiveTimerEntity,
        val restartedTimer: ActiveTimerEntity,
    )

    fun resolve(local: ActiveTimerEntity, remote: ActiveTimerEntity): ActiveTimerEntity {
        require(local.timerId == remote.timerId) {
            "Cannot resolve timers with different timerIds: local=${local.timerId}, remote=${remote.timerId}"
        }

        val localTerminal = local.status.isTerminal
        val remoteTerminal = remote.status.isTerminal
        if (localTerminal != remoteTerminal) {
            return if (localTerminal) local else remote
        }

        val timestampDiff = local.updatedAtEpochMs.compareTo(remote.updatedAtEpochMs)
        if (timestampDiff != 0) {
            return if (timestampDiff > 0) local else remote
        }

        return if (compareForTieBreak(local, remote) >= 0) local else remote
    }

    fun resolveIncoming(
        existingLocal: ActiveTimerEntity?,
        incomingRemote: ActiveTimerEntity,
    ): ActiveTimerEntity {
        if (existingLocal == null) return incomingRemote
        return resolve(existingLocal, incomingRemote)
    }

    /**
     * Merges local and remote snapshots by `timerId`, resolving conflicts before dropping expired
     * tombstones so even an expired local tombstone blocks resurrecting a stale remote active timer.
     */
    fun mergeTimers(
        localTimers: List<ActiveTimerEntity>,
        remoteTimers: List<ActiveTimerEntity>,
        nowEpochMs: Long,
    ): List<ActiveTimerEntity> {
        val merged = LinkedHashMap<String, ActiveTimerEntity>(localTimers.size + remoteTimers.size)
        for (timer in localTimers) {
            val existing = merged[timer.timerId]
            merged[timer.timerId] = if (existing == null) timer else resolve(existing, timer)
        }
        for (timer in remoteTimers) {
            val existing = merged[timer.timerId]
            merged[timer.timerId] = if (existing == null) timer else resolve(existing, timer)
        }
        return merged.values.filterNot { isExpiredTombstone(it, nowEpochMs) }
    }

    fun generateTimerId(): String {
        val candidate = uuidProvider()
        require(candidate.isNotBlank()) { "Generated timerId must not be blank" }
        return candidate
    }

    fun generateFreshTimerId(excludingTimerId: String): String {
        repeat(MAX_UUID_RETRIES) {
            val candidate = uuidProvider()
            if (candidate.isNotBlank() && candidate != excludingTimerId) {
                return candidate
            }
        }
        var fallback = UUID.randomUUID().toString()
        while (fallback == excludingTimerId) {
            fallback = UUID.randomUUID().toString()
        }
        return fallback
    }

    fun createRestartTransition(
        previousTimer: ActiveTimerEntity,
        restartedAtEpochMs: Long,
        originDevice: String,
    ): RestartResult {
        require(previousTimer.originalDurationMs > 0L) {
            "originalDurationMs must be positive, got ${previousTimer.originalDurationMs}"
        }

        val previousTerminalStatus = when {
            previousTimer.status == TimerStatus.RINGING -> TimerStatus.DISMISSED
            previousTimer.status.isTerminal -> previousTimer.status
            else -> TimerStatus.CANCELLED
        }

        val terminatedPrevious = previousTimer.copy(
            remainingMs = 0L,
            endTimeEpochMs = null,
            status = previousTerminalStatus,
            updatedAtEpochMs = restartedAtEpochMs,
        )

        val restartedTimer = ActiveTimerEntity(
            timerId = generateFreshTimerId(excludingTimerId = previousTimer.timerId),
            presetId = previousTimer.presetId,
            label = previousTimer.label,
            originalDurationMs = previousTimer.originalDurationMs,
            remainingMs = previousTimer.originalDurationMs,
            endTimeEpochMs = restartedAtEpochMs + previousTimer.originalDurationMs,
            status = TimerStatus.RUNNING,
            soundId = previousTimer.soundId,
            originDevice = originDevice,
            updatedAtEpochMs = restartedAtEpochMs,
        )

        return RestartResult(
            terminatedPrevious = terminatedPrevious,
            restartedTimer = restartedTimer,
        )
    }

    fun tombstoneCutoffEpochMs(nowEpochMs: Long): Long = nowEpochMs - TOMBSTONE_RETENTION_MS

    fun isExpiredTombstone(timer: ActiveTimerEntity, nowEpochMs: Long): Boolean =
        timer.status.isTerminal && timer.updatedAtEpochMs < tombstoneCutoffEpochMs(nowEpochMs)

    fun filterExpiredTombstones(
        timers: List<ActiveTimerEntity>,
        nowEpochMs: Long,
    ): List<ActiveTimerEntity> = timers.filter { isExpiredTombstone(it, nowEpochMs) }

    private fun compareForTieBreak(a: ActiveTimerEntity, b: ActiveTimerEntity): Int {
        val statusDiff = statusRank(a.status).compareTo(statusRank(b.status))
        if (statusDiff != 0) return statusDiff

        val originRankDiff = originRank(a.originDevice).compareTo(originRank(b.originDevice))
        if (originRankDiff != 0) return originRankDiff

        val originNameDiff = a.originDevice.compareTo(b.originDevice)
        if (originNameDiff != 0) return originNameDiff

        val endTimePresenceDiff = (a.endTimeEpochMs != null).compareTo(b.endTimeEpochMs != null)
        if (endTimePresenceDiff != 0) return endTimePresenceDiff

        val endTimeDiff = (a.endTimeEpochMs ?: Long.MIN_VALUE)
            .compareTo(b.endTimeEpochMs ?: Long.MIN_VALUE)
        if (endTimeDiff != 0) return endTimeDiff

        val remainingDiff = a.remainingMs.compareTo(b.remainingMs)
        if (remainingDiff != 0) return remainingDiff

        val labelDiff = a.label.compareTo(b.label)
        if (labelDiff != 0) return labelDiff

        val presetDiff = compareValues(a.presetId, b.presetId)
        if (presetDiff != 0) return presetDiff

        val soundDiff = compareValues(a.soundId, b.soundId)
        if (soundDiff != 0) return soundDiff

        return a.originalDurationMs.compareTo(b.originalDurationMs)
    }

    private fun statusRank(status: TimerStatus): Int = when (status) {
        TimerStatus.DISMISSED -> 5
        TimerStatus.CANCELLED -> 4
        TimerStatus.RINGING -> 3
        TimerStatus.PAUSED -> 2
        TimerStatus.RUNNING -> 1
    }

    private fun originRank(originDevice: String): Int = when (originDevice) {
        DeviceOrigin.PHONE -> 2
        DeviceOrigin.WEAR -> 1
        else -> 0
    }

    companion object {
        const val TOMBSTONE_RETENTION_MS: Long = 48L * 60L * 60L * 1000L
        private const val MAX_UUID_RETRIES = 16
    }
}
