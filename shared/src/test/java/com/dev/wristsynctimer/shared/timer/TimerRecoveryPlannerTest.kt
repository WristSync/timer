package com.dev.wristsynctimer.shared.timer

import com.dev.wristsynctimer.shared.database.ActiveTimerEntity
import com.dev.wristsynctimer.shared.model.DeviceOrigin
import com.dev.wristsynctimer.shared.model.TimerStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TimerRecoveryPlannerTest {
    private val now = 1_700_000_000_000L

    private fun timer(
        timerId: String = "timer-1",
        label: String = "Tea",
        originalDurationMs: Long = 300_000L,
        remainingMs: Long = 120_000L,
        endTimeEpochMs: Long? = now + 120_000L,
        status: TimerStatus = TimerStatus.RUNNING,
        soundId: String? = null,
        updatedAtEpochMs: Long = now - 10_000L,
    ): ActiveTimerEntity = ActiveTimerEntity(
        timerId = timerId,
        presetId = null,
        label = label,
        originalDurationMs = originalDurationMs,
        remainingMs = remainingMs,
        endTimeEpochMs = endTimeEpochMs,
        status = status,
        soundId = soundId,
        originDevice = DeviceOrigin.PHONE,
        updatedAtEpochMs = updatedAtEpochMs,
    )

    @Test
    fun plan_classifiesFutureAndExpiredTimersIncludingBoundary() {
        val futureTimer = timer(timerId = "future", endTimeEpochMs = now + 1L)
        val exactBoundaryTimer = timer(timerId = "boundary", endTimeEpochMs = now)
        val expiredTimer = timer(timerId = "expired", endTimeEpochMs = now - 30_000L)

        val plan = TimerRecoveryPlanner.plan(
            timers = listOf(futureTimer, exactBoundaryTimer, expiredTimer),
            nowEpochMs = now,
        )

        assertEquals(listOf(futureTimer), plan.timersToSchedule)
        assertEquals(listOf("boundary", "expired"), plan.expiredTimersToRing.map { it.timerId })
        assertTrue(plan.expiredTimersToRing.all { it.status == TimerStatus.RINGING })
        assertTrue(plan.expiredTimersToRing.all { it.remainingMs == 0L && it.endTimeEpochMs == null })
        assertTrue(plan.expiredTimersToRing.all { it.updatedAtEpochMs == now })
        assertEquals("boundary", plan.primaryRingingTimer?.timerId)
        assertEquals(plan.expiredTimersToRing, plan.timersToPersist)
    }

    @Test
    fun plan_multipleExpiredTimersSelectsMostRecentlyExpired() {
        val olderExpired = timer(timerId = "older", endTimeEpochMs = now - 120_000L)
        val newerExpired = timer(timerId = "newer", endTimeEpochMs = now - 5_000L)

        val plan = TimerRecoveryPlanner.plan(listOf(olderExpired, newerExpired), nowEpochMs = now)

        assertEquals(2, plan.expiredTimersToRing.size)
        assertEquals("newer", plan.primaryRingingTimer?.timerId)
    }

    @Test
    fun plan_alreadyRingingVsNewlyExpiredSelectsNewerEffectiveRingTime() {
        val alreadyRingingNewer = timer(
            timerId = "ringing-newer",
            status = TimerStatus.RINGING,
            remainingMs = 0L,
            endTimeEpochMs = null,
            updatedAtEpochMs = now - 2_000L,
        )
        val expiredOlder = timer(
            timerId = "expired-older",
            status = TimerStatus.RUNNING,
            endTimeEpochMs = now - 30_000L,
            updatedAtEpochMs = now - 300_000L,
        )
        val planA = TimerRecoveryPlanner.plan(listOf(alreadyRingingNewer, expiredOlder), now)
        assertEquals("ringing-newer", planA.primaryRingingTimer?.timerId)

        val alreadyRingingOlder = alreadyRingingNewer.copy(
            timerId = "ringing-older",
            updatedAtEpochMs = now - 60_000L,
        )
        val expiredNewer = expiredOlder.copy(
            timerId = "expired-newer",
            endTimeEpochMs = now - 1_000L,
        )
        val planB = TimerRecoveryPlanner.plan(listOf(alreadyRingingOlder, expiredNewer), now)
        assertEquals("expired-newer", planB.primaryRingingTimer?.timerId)
    }

    @Test
    fun plan_handlesMixedActiveAndTerminalTimers() {
        val running = timer(timerId = "running", endTimeEpochMs = now + 60_000L)
        val paused = timer(
            timerId = "paused",
            status = TimerStatus.PAUSED,
            remainingMs = 45_000L,
            endTimeEpochMs = null,
        )
        val ringing = timer(
            timerId = "ringing",
            status = TimerStatus.RINGING,
            remainingMs = 0L,
            endTimeEpochMs = null,
            updatedAtEpochMs = now - 5_000L,
        )
        val dismissed = timer(
            timerId = "dismissed",
            status = TimerStatus.DISMISSED,
            remainingMs = 0L,
            endTimeEpochMs = null,
        )
        val cancelled = timer(
            timerId = "cancelled",
            status = TimerStatus.CANCELLED,
            remainingMs = 0L,
            endTimeEpochMs = null,
        )

        val plan = TimerRecoveryPlanner.plan(
            timers = listOf(running, paused, ringing, dismissed, cancelled),
            nowEpochMs = now,
        )

        assertEquals(listOf(running), plan.timersToSchedule)
        assertEquals(listOf(paused), plan.pausedTimers)
        assertEquals(listOf(ringing), plan.alreadyRingingTimers)
        assertTrue(plan.expiredTimersToRing.isEmpty())
        assertTrue(plan.repairedRunningTimers.isEmpty())
        assertTrue(plan.timersToPersist.isEmpty())
        assertEquals(ringing, plan.primaryRingingTimer)
    }

    @Test
    fun plan_repairsMissingEndTimeOnRunningTimer() {
        val missingEndPositive = timer(
            timerId = "repair-me",
            status = TimerStatus.RUNNING,
            remainingMs = 90_000L,
            endTimeEpochMs = null,
        )
        val missingEndZero = timer(
            timerId = "expire-me",
            status = TimerStatus.RUNNING,
            remainingMs = 0L,
            endTimeEpochMs = null,
        )

        val plan = TimerRecoveryPlanner.plan(
            timers = listOf(missingEndPositive, missingEndZero),
            nowEpochMs = now,
        )

        assertEquals(1, plan.repairedRunningTimers.size)
        val repaired = plan.repairedRunningTimers.single()
        assertEquals("repair-me", repaired.timerId)
        assertEquals(now + 90_000L, repaired.endTimeEpochMs)
        assertEquals(now, repaired.updatedAtEpochMs)
        assertEquals(listOf(repaired), plan.timersToSchedule)

        assertEquals(1, plan.expiredTimersToRing.size)
        assertEquals("expire-me", plan.expiredTimersToRing.single().timerId)
        assertEquals(TimerStatus.RINGING, plan.expiredTimersToRing.single().status)
        assertEquals("expire-me", plan.primaryRingingTimer?.timerId)
        assertEquals(2, plan.timersToPersist.size)
    }

    @Test
    fun plan_clockForwardTriggersRingingAndClockBackwardKeepsSchedule() {
        val targetEnd = now + 60_000L
        val running = timer(timerId = "t1", endTimeEpochMs = targetEnd)

        val afterForwardJump = TimerRecoveryPlanner.plan(listOf(running), nowEpochMs = now + 120_000L)
        assertTrue(afterForwardJump.timersToSchedule.isEmpty())
        assertEquals(listOf("t1"), afterForwardJump.expiredTimersToRing.map { it.timerId })
        assertEquals("t1", afterForwardJump.primaryRingingTimer?.timerId)

        val afterBackwardJump = TimerRecoveryPlanner.plan(listOf(running), nowEpochMs = now - 60_000L)
        assertEquals(listOf(running), afterBackwardJump.timersToSchedule)
        assertTrue(afterBackwardJump.expiredTimersToRing.isEmpty())
        assertNull(afterBackwardJump.primaryRingingTimer)
    }
}
