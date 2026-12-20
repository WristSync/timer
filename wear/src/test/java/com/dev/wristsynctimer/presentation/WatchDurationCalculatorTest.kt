package com.dev.wristsynctimer.presentation

import com.dev.wristsynctimer.shared.database.ActiveTimerEntity
import com.dev.wristsynctimer.shared.model.DeviceOrigin
import com.dev.wristsynctimer.shared.model.TimerStatus
import org.junit.Assert.assertEquals
import org.junit.Test

class WatchDurationCalculatorTest {

    @Test
    fun clampsHoursMinutesAndSecondsAndConvertsToMillis() {
        assertEquals(0, WatchDurationCalculator.clampHours(-5))
        assertEquals(23, WatchDurationCalculator.clampHours(48))
        assertEquals(0, WatchDurationCalculator.clampMinutesOrSeconds(-1))
        assertEquals(59, WatchDurationCalculator.clampMinutesOrSeconds(90))

        assertEquals(
            3_723_000L,
            WatchDurationCalculator.toDurationMs(hours = 1, minutes = 2, seconds = 3),
        )
        assertEquals(
            (23L * 3_600L + 59L * 60L + 59L) * 1_000L,
            WatchDurationCalculator.toDurationMs(hours = 99, minutes = 99, seconds = 99),
        )
        assertEquals(0L, WatchDurationCalculator.toDurationMs(hours = -1, minutes = -2, seconds = -3))
    }

    @Test
    fun computesRemainingMsAndProgressAcrossStatuses() {
        val running = ActiveTimerEntity(
            timerId = "r1",
            label = "Tea",
            originalDurationMs = 100_000L,
            remainingMs = 100_000L,
            endTimeEpochMs = 200_000L,
            status = TimerStatus.RUNNING,
            originDevice = DeviceOrigin.WEAR,
            updatedAtEpochMs = 100_000L,
        )
        assertEquals(40_000L, WatchDurationCalculator.computeRemainingMs(running, nowEpochMs = 160_000L))
        assertEquals(0.4f, WatchDurationCalculator.computeProgress(running, nowEpochMs = 160_000L), 0.0001f)
        assertEquals(0L, WatchDurationCalculator.computeRemainingMs(running, nowEpochMs = 250_000L))
        assertEquals(0f, WatchDurationCalculator.computeProgress(running, nowEpochMs = 250_000L), 0.0001f)

        val paused = running.copy(status = TimerStatus.PAUSED, remainingMs = 25_000L, endTimeEpochMs = null)
        assertEquals(25_000L, WatchDurationCalculator.computeRemainingMs(paused, nowEpochMs = 500_000L))
        assertEquals(0.25f, WatchDurationCalculator.computeProgress(paused, nowEpochMs = 500_000L), 0.0001f)

        val ringing = running.copy(status = TimerStatus.RINGING, remainingMs = 0L, endTimeEpochMs = null)
        assertEquals(0L, WatchDurationCalculator.computeRemainingMs(ringing, nowEpochMs = 160_000L))
        assertEquals(0f, WatchDurationCalculator.computeProgress(ringing, nowEpochMs = 160_000L), 0.0001f)

        val zeroOriginal = paused.copy(originalDurationMs = 0L)
        assertEquals(0f, WatchDurationCalculator.computeProgress(zeroOriginal, nowEpochMs = 160_000L), 0.0001f)
    }
}
