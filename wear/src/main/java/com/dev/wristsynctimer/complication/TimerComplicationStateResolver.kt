package com.dev.wristsynctimer.complication

import com.dev.wristsynctimer.shared.database.ActiveTimerEntity
import com.dev.wristsynctimer.shared.model.TimerStatus
import com.dev.wristsynctimer.shared.timer.TimerRecoveryPlanner

sealed interface TimerComplicationState {
    data class Ringing(
        val timer: ActiveTimerEntity,
        val totalRingingCount: Int,
    ) : TimerComplicationState

    data class Running(
        val timer: ActiveTimerEntity,
        val endTimeEpochMs: Long,
        val remainingMs: Long,
    ) : TimerComplicationState

    data class Paused(
        val timer: ActiveTimerEntity,
        val remainingMs: Long,
    ) : TimerComplicationState

    data object Idle : TimerComplicationState
}

/**
 * Pure selection logic for the Watch Face Complication: prioritizes ringing timers, then the
 * soonest-expiring running timer, then paused timers, falling back cleanly to [TimerComplicationState.Idle].
 */
object TimerComplicationStateResolver {
    fun resolve(
        activeTimers: List<ActiveTimerEntity>,
        nowEpochMs: Long,
    ): TimerComplicationState {
        val nonTerminal = activeTimers.filterNot { it.status.isTerminal }

        val ringingTimers = nonTerminal.filter { it.status == TimerStatus.RINGING }
        if (ringingTimers.isNotEmpty()) {
            val primary = TimerRecoveryPlanner.selectPrimaryRingingTimer(ringingTimers)
                ?: ringingTimers.first()
            return TimerComplicationState.Ringing(
                timer = primary,
                totalRingingCount = ringingTimers.size,
            )
        }

        val nextRunning = nonTerminal
            .asSequence()
            .filter { it.status == TimerStatus.RUNNING && it.endTimeEpochMs != null }
            .minWithOrNull(
                compareBy<ActiveTimerEntity> { requireNotNull(it.endTimeEpochMs) }
                    .thenBy { it.timerId },
            )
        if (nextRunning != null) {
            val endTime = requireNotNull(nextRunning.endTimeEpochMs)
            return if (endTime <= nowEpochMs) {
                TimerComplicationState.Ringing(timer = nextRunning, totalRingingCount = 1)
            } else {
                TimerComplicationState.Running(
                    timer = nextRunning,
                    endTimeEpochMs = endTime,
                    remainingMs = endTime - nowEpochMs,
                )
            }
        }

        val nextPaused = nonTerminal
            .asSequence()
            .filter { it.status == TimerStatus.PAUSED }
            .minWithOrNull(
                compareBy<ActiveTimerEntity> { it.remainingMs.coerceAtLeast(0L) }
                    .thenByDescending { it.updatedAtEpochMs }
                    .thenBy { it.timerId },
            )
        if (nextPaused != null) {
            return TimerComplicationState.Paused(
                timer = nextPaused,
                remainingMs = nextPaused.remainingMs.coerceAtLeast(0L),
            )
        }

        return TimerComplicationState.Idle
    }
}
