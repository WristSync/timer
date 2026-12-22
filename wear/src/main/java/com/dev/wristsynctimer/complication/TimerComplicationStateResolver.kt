package com.dev.wristsynctimer.complication

import com.dev.wristsynctimer.shared.database.ActiveTimerEntity
import com.dev.wristsynctimer.shared.model.TimerStatus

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
 * Pure selection logic for the Watch Face Complication:
 * 1. `RINGING` (and overdue `RUNNING`): soonest `endTimeEpochMs ASC` (falling back to
 *    most recently updated `updatedAtEpochMs DESC` when `endTimeEpochMs` is null), tie-broken by `timerId`.
 * 2. `RUNNING`: soonest `endTimeEpochMs ASC`, tie-broken by `timerId`.
 * 3. `PAUSED`: most recently updated `updatedAtEpochMs DESC`, tie-broken by `remainingMs ASC` and `timerId`.
 * 4. `IDLE`: when no non-terminal timers exist.
 */
object TimerComplicationStateResolver {
    fun resolve(
        activeTimers: List<ActiveTimerEntity>,
        nowEpochMs: Long,
    ): TimerComplicationState {
        val nonTerminal = activeTimers.filterNot { it.status.isTerminal }

        val ringingTimers = nonTerminal.filter { it.status == TimerStatus.RINGING }
        if (ringingTimers.isNotEmpty()) {
            val primary = ringingTimers.minWithOrNull(
                compareBy<ActiveTimerEntity> { it.endTimeEpochMs ?: Long.MAX_VALUE }
                    .thenByDescending { it.updatedAtEpochMs }
                    .thenBy { it.timerId },
            ) ?: ringingTimers.first()
            return TimerComplicationState.Ringing(
                timer = primary,
                totalRingingCount = ringingTimers.size,
            )
        }

        val runningTimers = nonTerminal.filter {
            it.status == TimerStatus.RUNNING && it.endTimeEpochMs != null
        }

        val overdueRunning = runningTimers.filter { requireNotNull(it.endTimeEpochMs) <= nowEpochMs }
        if (overdueRunning.isNotEmpty()) {
            val primary = overdueRunning.minWithOrNull(
                compareBy<ActiveTimerEntity> { requireNotNull(it.endTimeEpochMs) }
                    .thenBy { it.timerId },
            ) ?: overdueRunning.first()
            return TimerComplicationState.Ringing(
                timer = primary,
                totalRingingCount = overdueRunning.size,
            )
        }

        val nextRunning = runningTimers.minWithOrNull(
            compareBy<ActiveTimerEntity> { requireNotNull(it.endTimeEpochMs) }
                .thenBy { it.timerId },
        )
        if (nextRunning != null) {
            val endTime = requireNotNull(nextRunning.endTimeEpochMs)
            return TimerComplicationState.Running(
                timer = nextRunning,
                endTimeEpochMs = endTime,
                remainingMs = endTime - nowEpochMs,
            )
        }

        val nextPaused = nonTerminal
            .asSequence()
            .filter { it.status == TimerStatus.PAUSED }
            .minWithOrNull(
                compareByDescending<ActiveTimerEntity> { it.updatedAtEpochMs }
                    .thenBy { it.remainingMs.coerceAtLeast(0L) }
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
