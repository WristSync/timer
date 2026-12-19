package com.dev.wristsynctimer.shared.timer

import com.dev.wristsynctimer.shared.database.ActiveTimerEntity
import com.dev.wristsynctimer.shared.model.TimerStatus

/**
 * Pure Kotlin planner that classifies persisted timers on boot, time change, or timezone change.
 */
object TimerRecoveryPlanner {
    data class TimerRecoveryPlan(
        val timersToSchedule: List<ActiveTimerEntity>,
        val expiredTimersToRing: List<ActiveTimerEntity>,
        val repairedRunningTimers: List<ActiveTimerEntity>,
        val alreadyRingingTimers: List<ActiveTimerEntity>,
        val pausedTimers: List<ActiveTimerEntity>,
        val primaryRingingTimer: ActiveTimerEntity?,
    ) {
        val timersToPersist: List<ActiveTimerEntity>
            get() = repairedRunningTimers + expiredTimersToRing

        val allRingingTimers: List<ActiveTimerEntity>
            get() = alreadyRingingTimers + expiredTimersToRing
    }

    private data class RingingCandidate(
        val entity: ActiveTimerEntity,
        val effectiveRingTimeMs: Long,
    )

    fun plan(timers: List<ActiveTimerEntity>, nowEpochMs: Long): TimerRecoveryPlan {
        val timersToSchedule = mutableListOf<ActiveTimerEntity>()
        val expiredTimersToRing = mutableListOf<ActiveTimerEntity>()
        val repairedRunningTimers = mutableListOf<ActiveTimerEntity>()
        val alreadyRingingTimers = mutableListOf<ActiveTimerEntity>()
        val pausedTimers = mutableListOf<ActiveTimerEntity>()
        val ringingCandidates = mutableListOf<RingingCandidate>()

        for (timer in timers) {
            when (timer.status) {
                TimerStatus.RUNNING -> {
                    val endTime = timer.endTimeEpochMs
                    if (endTime != null) {
                        if (endTime > nowEpochMs) {
                            timersToSchedule.add(timer)
                        } else {
                            val ringing = timer.copy(
                                remainingMs = 0L,
                                endTimeEpochMs = null,
                                status = TimerStatus.RINGING,
                                updatedAtEpochMs = nowEpochMs,
                            )
                            expiredTimersToRing.add(ringing)
                            ringingCandidates.add(
                                RingingCandidate(
                                    entity = ringing,
                                    effectiveRingTimeMs = endTime,
                                ),
                            )
                        }
                    } else if (timer.remainingMs > 0L) {
                        val repaired = timer.copy(
                            endTimeEpochMs = nowEpochMs + timer.remainingMs,
                            updatedAtEpochMs = nowEpochMs,
                        )
                        repairedRunningTimers.add(repaired)
                        timersToSchedule.add(repaired)
                    } else {
                        val ringing = timer.copy(
                            remainingMs = 0L,
                            endTimeEpochMs = null,
                            status = TimerStatus.RINGING,
                            updatedAtEpochMs = nowEpochMs,
                        )
                        expiredTimersToRing.add(ringing)
                        ringingCandidates.add(
                            RingingCandidate(
                                entity = ringing,
                                effectiveRingTimeMs = ringing.updatedAtEpochMs,
                            ),
                        )
                    }
                }

                TimerStatus.RINGING -> {
                    alreadyRingingTimers.add(timer)
                    ringingCandidates.add(
                        RingingCandidate(
                            entity = timer,
                            effectiveRingTimeMs = timer.updatedAtEpochMs,
                        ),
                    )
                }

                TimerStatus.PAUSED -> pausedTimers.add(timer)
                TimerStatus.DISMISSED, TimerStatus.CANCELLED -> Unit
            }
        }

        val primaryRingingTimer = ringingCandidates
            .maxWithOrNull(
                compareBy<RingingCandidate> { it.effectiveRingTimeMs }
                    .thenBy { it.entity.timerId },
            )
            ?.entity

        return TimerRecoveryPlan(
            timersToSchedule = timersToSchedule,
            expiredTimersToRing = expiredTimersToRing,
            repairedRunningTimers = repairedRunningTimers,
            alreadyRingingTimers = alreadyRingingTimers,
            pausedTimers = pausedTimers,
            primaryRingingTimer = primaryRingingTimer,
        )
    }

    fun selectPrimaryRingingTimer(ringingTimers: List<ActiveTimerEntity>): ActiveTimerEntity? =
        ringingTimers
            .asSequence()
            .filter { it.status == TimerStatus.RINGING }
            .maxWithOrNull(
                compareBy<ActiveTimerEntity> { it.updatedAtEpochMs }
                    .thenBy { it.timerId },
            )
}
