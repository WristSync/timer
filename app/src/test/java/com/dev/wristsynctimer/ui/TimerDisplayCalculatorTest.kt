package com.dev.wristsynctimer.ui

import com.dev.wristsynctimer.shared.database.ActiveTimerEntity
import com.dev.wristsynctimer.shared.database.TimerPresetEntity
import com.dev.wristsynctimer.shared.model.DeviceOrigin
import com.dev.wristsynctimer.shared.model.TimerStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TimerDisplayCalculatorTest {

    @Test
    fun computeRemainingMsHandlesRunningPausedRingingAndTerminal() {
        val running = ActiveTimerEntity(
            timerId = "t1",
            label = "Pasta",
            originalDurationMs = 60_000L,
            remainingMs = 60_000L,
            endTimeEpochMs = 150_000L,
            status = TimerStatus.RUNNING,
            originDevice = DeviceOrigin.PHONE,
            updatedAtEpochMs = 90_000L,
        )
        assertEquals(50_000L, TimerDisplayCalculator.computeRemainingMs(running, nowEpochMs = 100_000L))
        assertEquals(0L, TimerDisplayCalculator.computeRemainingMs(running, nowEpochMs = 200_000L))

        val paused = running.copy(status = TimerStatus.PAUSED, remainingMs = 23_456L, endTimeEpochMs = null)
        assertEquals(23_456L, TimerDisplayCalculator.computeRemainingMs(paused, nowEpochMs = 199_999L))

        val ringing = running.copy(status = TimerStatus.RINGING, remainingMs = 0L, endTimeEpochMs = null)
        assertEquals(0L, TimerDisplayCalculator.computeRemainingMs(ringing, nowEpochMs = 100_000L))

        val dismissed = running.copy(status = TimerStatus.DISMISSED, remainingMs = 10_000L, endTimeEpochMs = null)
        assertEquals(0L, TimerDisplayCalculator.computeRemainingMs(dismissed, nowEpochMs = 100_000L))
    }

    @Test
    fun computeProgressClampsBetweenZeroAndOne() {
        val running = ActiveTimerEntity(
            timerId = "t1",
            label = "Tea",
            originalDurationMs = 100_000L,
            remainingMs = 100_000L,
            endTimeEpochMs = 150_000L,
            status = TimerStatus.RUNNING,
            originDevice = DeviceOrigin.PHONE,
            updatedAtEpochMs = 50_000L,
        )
        assertEquals(0.5f, TimerDisplayCalculator.computeProgress(running, nowEpochMs = 100_000L), 0.001f)
        assertEquals(1f, TimerDisplayCalculator.computeProgress(running, nowEpochMs = 10_000L), 0.001f)
        assertEquals(0f, TimerDisplayCalculator.computeProgress(running, nowEpochMs = 200_000L), 0.001f)

        val ringing = running.copy(status = TimerStatus.RINGING, endTimeEpochMs = null)
        assertEquals(0f, TimerDisplayCalculator.computeProgress(ringing, nowEpochMs = 100_000L), 0.001f)

        val zeroDuration = running.copy(originalDurationMs = 0L)
        assertEquals(0f, TimerDisplayCalculator.computeProgress(zeroDuration, nowEpochMs = 100_000L), 0.001f)
    }

    @Test
    fun toDurationMsAndSplitDurationMsRoundTripAndClamp() {
        val ms = TimerDisplayCalculator.toDurationMs(hours = 2, minutes = 15, seconds = 42)
        assertEquals((2 * 3600 + 15 * 60 + 42) * 1000L, ms)
        assertEquals(
            TimerDisplayCalculator.DurationParts(hours = 2, minutes = 15, seconds = 42),
            TimerDisplayCalculator.splitDurationMs(ms),
        )

        assertEquals(
            TimerDisplayCalculator.toDurationMs(99, 59, 59),
            TimerDisplayCalculator.toDurationMs(120, 75, 99),
        )
        assertEquals(
            TimerDisplayCalculator.DurationParts(hours = 99, minutes = 59, seconds = 59),
            TimerDisplayCalculator.splitDurationMs(Long.MAX_VALUE / 2),
        )
    }

    @Test
    fun soundUsageChecksPresetsAndNonTerminalActiveTimers() {
        val presets = listOf(
            TimerPresetEntity(
                presetId = "p1",
                label = "Laundry",
                durationMs = 60_000L,
                soundId = "s1",
                isFavorite = true,
                updatedAtEpochMs = 1L,
            ),
            TimerPresetEntity(
                presetId = "p2",
                label = "Tea",
                durationMs = 60_000L,
                soundId = null,
                isFavorite = false,
                updatedAtEpochMs = 2L,
            ),
        )
        val activeTimers = listOf(
            ActiveTimerEntity(
                timerId = "t1",
                label = "Bake",
                originalDurationMs = 60_000L,
                remainingMs = 30_000L,
                endTimeEpochMs = 90_000L,
                status = TimerStatus.RUNNING,
                soundId = "s2",
                originDevice = DeviceOrigin.PHONE,
                updatedAtEpochMs = 60_000L,
            ),
            ActiveTimerEntity(
                timerId = "t2",
                label = "Done",
                originalDurationMs = 60_000L,
                remainingMs = 0L,
                endTimeEpochMs = null,
                status = TimerStatus.DISMISSED,
                soundId = "s3",
                originDevice = DeviceOrigin.PHONE,
                updatedAtEpochMs = 60_000L,
            ),
        )

        assertEquals(1, TimerDisplayCalculator.countPresetsUsingSound("s1", presets))
        assertFalse(TimerDisplayCalculator.isSoundDeletable("s1", presets, activeTimers))
        assertFalse(TimerDisplayCalculator.isSoundDeletable("s2", presets, activeTimers))
        assertTrue(TimerDisplayCalculator.isSoundDeletable("s3", presets, activeTimers))
        assertTrue(TimerDisplayCalculator.isSoundDeletable("s4", presets, activeTimers))
    }
}
