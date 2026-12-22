package com.dev.wristsynctimer.complication

import com.dev.wristsynctimer.shared.database.ActiveTimerEntity
import com.dev.wristsynctimer.shared.model.DeviceOrigin
import com.dev.wristsynctimer.shared.model.TimerStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TimerComplicationStateResolverTest {

    @Test
    fun returnsIdleWhenEmptyOrOnlyTombstones() {
        val tombstones = listOf(
            timer("d1", TimerStatus.DISMISSED),
            timer("c1", TimerStatus.CANCELLED),
        )
        assertEquals(
            TimerComplicationState.Idle,
            TimerComplicationStateResolver.resolve(emptyList(), nowEpochMs = 10_000L),
        )
        assertEquals(
            TimerComplicationState.Idle,
            TimerComplicationStateResolver.resolve(tombstones, nowEpochMs = 10_000L),
        )
    }

    @Test
    fun selectsSoonestExpiringRunningTimerAndBreaksTiesById() {
        val now = 10_000L
        val timers = listOf(
            timer("late", TimerStatus.RUNNING, endTimeEpochMs = 90_000L),
            timer("tie-b", TimerStatus.RUNNING, endTimeEpochMs = 30_000L),
            timer("tie-a", TimerStatus.RUNNING, endTimeEpochMs = 30_000L),
            timer("paused", TimerStatus.PAUSED, remainingMs = 5_000L),
        )

        val resolved = TimerComplicationStateResolver.resolve(timers, nowEpochMs = now)
        assertTrue(resolved is TimerComplicationState.Running)
        val running = resolved as TimerComplicationState.Running
        assertEquals("tie-a", running.timer.timerId)
        assertEquals(30_000L, running.endTimeEpochMs)
        assertEquals(20_000L, running.remainingMs)
    }

    @Test
    fun ringingTakesPrecedenceOverRunningAndPausedAndOrdersBySoonestEndTime() {
        val now = 50_000L
        val timers = listOf(
            timer("run", TimerStatus.RUNNING, endTimeEpochMs = 80_000L),
            timer("paused", TimerStatus.PAUSED, remainingMs = 5_000L, updatedAtEpochMs = 99_000L),
            timer("ring-late", TimerStatus.RINGING, endTimeEpochMs = 48_000L, updatedAtEpochMs = 49_000L),
            timer("ring-soon", TimerStatus.RINGING, endTimeEpochMs = 42_000L, updatedAtEpochMs = 45_000L),
            timer("ring-null", TimerStatus.RINGING, endTimeEpochMs = null, updatedAtEpochMs = 55_000L),
        )

        val resolved = TimerComplicationStateResolver.resolve(timers, nowEpochMs = now)
        assertTrue(resolved is TimerComplicationState.Ringing)
        val ringing = resolved as TimerComplicationState.Ringing
        assertEquals("ring-soon", ringing.timer.timerId)
        assertEquals(3, ringing.totalRingingCount)
    }

    @Test
    fun ringingWithNullEndTimeFallsBackToMostRecentlyUpdated() {
        val now = 50_000L
        val timers = listOf(
            timer("ring-old", TimerStatus.RINGING, endTimeEpochMs = null, updatedAtEpochMs = 45_000L),
            timer("ring-new", TimerStatus.RINGING, endTimeEpochMs = null, updatedAtEpochMs = 49_000L),
        )

        val resolved = TimerComplicationStateResolver.resolve(timers, nowEpochMs = now)
        assertTrue(resolved is TimerComplicationState.Ringing)
        val ringing = resolved as TimerComplicationState.Ringing
        assertEquals("ring-new", ringing.timer.timerId)
        assertEquals(2, ringing.totalRingingCount)
    }

    @Test
    fun overdueRunningTimersResolveAsRingingOrderedBySoonestEndTime() {
        val now = 50_000L
        val timers = listOf(
            timer("future", TimerStatus.RUNNING, endTimeEpochMs = 80_000L),
            timer("overdue-late", TimerStatus.RUNNING, endTimeEpochMs = 50_000L),
            timer("overdue-early", TimerStatus.RUNNING, endTimeEpochMs = 40_000L),
        )

        val resolved = TimerComplicationStateResolver.resolve(timers, nowEpochMs = now)
        assertTrue(resolved is TimerComplicationState.Ringing)
        val ringing = resolved as TimerComplicationState.Ringing
        assertEquals("overdue-early", ringing.timer.timerId)
        assertEquals(2, ringing.totalRingingCount)
    }

    @Test
    fun fallsBackToMostRecentlyUpdatedPausedTimerAndBreaksTiesDeterministically() {
        val timers = listOf(
            timer("p-old-short", TimerStatus.PAUSED, remainingMs = 10_000L, updatedAtEpochMs = 100L),
            timer("p-new-long", TimerStatus.PAUSED, remainingMs = 60_000L, updatedAtEpochMs = 300L),
            timer("p-new-short-b", TimerStatus.PAUSED, remainingMs = 15_000L, updatedAtEpochMs = 300L),
            timer("p-new-short-a", TimerStatus.PAUSED, remainingMs = 15_000L, updatedAtEpochMs = 300L),
        )

        val resolved = TimerComplicationStateResolver.resolve(timers, nowEpochMs = 1_000L)
        assertTrue(resolved is TimerComplicationState.Paused)
        val paused = resolved as TimerComplicationState.Paused
        assertEquals("p-new-short-a", paused.timer.timerId)
        assertEquals(15_000L, paused.remainingMs)
    }

    private fun timer(
        id: String,
        status: TimerStatus,
        remainingMs: Long = 0L,
        endTimeEpochMs: Long? = null,
        updatedAtEpochMs: Long = 1_000L,
    ) = ActiveTimerEntity(
        timerId = id,
        label = "Laundry",
        originalDurationMs = 120_000L,
        remainingMs = remainingMs,
        endTimeEpochMs = endTimeEpochMs,
        status = status,
        originDevice = DeviceOrigin.WEAR,
        updatedAtEpochMs = updatedAtEpochMs,
    )
}
