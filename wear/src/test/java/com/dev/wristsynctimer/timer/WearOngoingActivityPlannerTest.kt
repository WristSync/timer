package com.dev.wristsynctimer.timer

import com.dev.wristsynctimer.shared.database.ActiveTimerEntity
import com.dev.wristsynctimer.shared.model.DeviceOrigin
import com.dev.wristsynctimer.shared.model.TimerStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class WearOngoingActivityPlannerTest {

    @Test
    fun returnsNullWhenOnlyRingingOrTerminalOrEmpty() {
        val timers = listOf(
            timer("r1", TimerStatus.RINGING),
            timer("d1", TimerStatus.DISMISSED),
            timer("c1", TimerStatus.CANCELLED),
        )
        assertNull(
            WearOngoingActivityPlanner.plan(
                activeTimers = emptyList(),
                nowEpochMs = 100_000L,
                nowElapsedRealtimeMs = 5_000L,
            ),
        )
        assertNull(
            WearOngoingActivityPlanner.plan(
                activeTimers = timers,
                nowEpochMs = 100_000L,
                nowElapsedRealtimeMs = 5_000L,
            ),
        )
    }

    @Test
    fun usesElapsedRealtimeTimebaseForRunningTimerAndPrefersSoonest() {
        val timers = listOf(
            timer("p1", TimerStatus.PAUSED, remainingMs = 10_000L),
            timer("run-late", TimerStatus.RUNNING, endTimeEpochMs = 190_000L, originalDurationMs = 120_000L),
            timer("run-soon", TimerStatus.RUNNING, endTimeEpochMs = 145_000L, originalDurationMs = 60_000L),
        )

        val spec = WearOngoingActivityPlanner.plan(
            activeTimers = timers,
            nowEpochMs = 100_000L,
            nowElapsedRealtimeMs = 7_500L,
        )
        assertNotNull(spec)
        requireNotNull(spec)
        assertEquals("run-soon", spec.primaryTimer.timerId)
        assertEquals(7_500L + 45_000L, spec.timeZeroElapsedMs)
        assertEquals(WearOngoingActivityPlanner.RUNNING_PAUSED_AT_SENTINEL_MS, spec.pausedAtElapsedMs)
        assertEquals(60_000L, spec.totalDurationMs)
    }

    @Test
    fun freezesElapsedRealtimeCountdownForPausedTimer() {
        val timers = listOf(
            timer("p-long", TimerStatus.PAUSED, remainingMs = 50_000L, originalDurationMs = 100_000L),
            timer("p-short", TimerStatus.PAUSED, remainingMs = 20_000L, originalDurationMs = 0L),
        )

        val spec = WearOngoingActivityPlanner.plan(
            activeTimers = timers,
            nowEpochMs = 100_000L,
            nowElapsedRealtimeMs = 3_200L,
        )
        assertNotNull(spec)
        requireNotNull(spec)
        assertEquals("p-short", spec.primaryTimer.timerId)
        assertEquals(3_200L + 20_000L, spec.timeZeroElapsedMs)
        assertEquals(3_200L, spec.pausedAtElapsedMs)
        assertEquals(WearOngoingActivityPlanner.UNKNOWN_TOTAL_DURATION_MS, spec.totalDurationMs)
    }

    private fun timer(
        id: String,
        status: TimerStatus,
        remainingMs: Long = 0L,
        endTimeEpochMs: Long? = null,
        originalDurationMs: Long = 60_000L,
    ) = ActiveTimerEntity(
        timerId = id,
        label = "Timer",
        originalDurationMs = originalDurationMs,
        remainingMs = remainingMs,
        endTimeEpochMs = endTimeEpochMs,
        status = status,
        originDevice = DeviceOrigin.WEAR,
        updatedAtEpochMs = 1_000L,
    )
}
