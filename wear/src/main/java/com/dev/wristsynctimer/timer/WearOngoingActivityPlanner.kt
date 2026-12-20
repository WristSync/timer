package com.dev.wristsynctimer.timer

import com.dev.wristsynctimer.shared.database.ActiveTimerEntity
import com.dev.wristsynctimer.shared.model.TimerStatus

/**
 * Parameters for building an `androidx.wear.ongoing.Status.TimerPart` in the
 * `SystemClock.elapsedRealtime()` timebase.
 */
data class OngoingActivitySpec(
    val primaryTimer: ActiveTimerEntity,
    val timeZeroElapsedMs: Long,
    val pausedAtElapsedMs: Long,
    val totalDurationMs: Long,
)

/**
 * Pure selection and timebase-conversion logic for `:wear`'s Ongoing Activity chip.
 */
object WearOngoingActivityPlanner {
    const val RUNNING_PAUSED_AT_SENTINEL_MS: Long = -1L
    const val UNKNOWN_TOTAL_DURATION_MS: Long = -1L

    fun plan(
        activeTimers: List<ActiveTimerEntity>,
        nowEpochMs: Long,
        nowElapsedRealtimeMs: Long,
    ): OngoingActivitySpec? {
        val runningTimer = activeTimers
            .asSequence()
            .filter { it.status == TimerStatus.RUNNING && it.endTimeEpochMs != null }
            .minWithOrNull(
                compareBy<ActiveTimerEntity> { requireNotNull(it.endTimeEpochMs) }
                    .thenBy { it.timerId },
            )

        val primaryTimer = runningTimer ?: activeTimers
            .asSequence()
            .filter { it.status == TimerStatus.PAUSED }
            .minWithOrNull(
                compareBy<ActiveTimerEntity> { it.remainingMs.coerceAtLeast(0L) }
                    .thenByDescending { it.updatedAtEpochMs }
                    .thenBy { it.timerId },
            )
            ?: return null

        val totalDurationMs = primaryTimer.originalDurationMs
            .takeIf { it > 0L }
            ?: UNKNOWN_TOTAL_DURATION_MS

        return if (primaryTimer.status == TimerStatus.RUNNING && primaryTimer.endTimeEpochMs != null) {
            val remainingMs = (primaryTimer.endTimeEpochMs!! - nowEpochMs).coerceAtLeast(0L)
            OngoingActivitySpec(
                primaryTimer = primaryTimer,
                timeZeroElapsedMs = nowElapsedRealtimeMs + remainingMs,
                pausedAtElapsedMs = RUNNING_PAUSED_AT_SENTINEL_MS,
                totalDurationMs = totalDurationMs,
            )
        } else {
            val remainingMs = primaryTimer.remainingMs.coerceAtLeast(0L)
            OngoingActivitySpec(
                primaryTimer = primaryTimer,
                timeZeroElapsedMs = nowElapsedRealtimeMs + remainingMs,
                pausedAtElapsedMs = nowElapsedRealtimeMs,
                totalDurationMs = totalDurationMs,
            )
        }
    }
}
