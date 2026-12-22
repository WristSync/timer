package com.dev.wristsynctimer.widget

import com.dev.wristsynctimer.shared.database.ActiveTimerEntity
import com.dev.wristsynctimer.shared.model.DeviceOrigin
import com.dev.wristsynctimer.shared.model.TimerStatus
import com.dev.wristsynctimer.shared.timer.TimerNotificationBridge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TimerWidgetItemPlannerTest {

    private val baseNowMs = 1_700_000_000_000L

    @Test
    fun plan_ordersRingingThenRunningThenPausedThenRecentCappedAtFive() {
        val activeTimers = listOf(
            timer(
                id = "paused-old",
                status = TimerStatus.PAUSED,
                endTime = null,
                remaining = 120_000L,
                updatedAt = baseNowMs + 1_000L,
            ),
            timer(
                id = "running-late",
                status = TimerStatus.RUNNING,
                endTime = baseNowMs + 600_000L,
                updatedAt = baseNowMs + 2_000L,
            ),
            timer(
                id = "ringing-late",
                status = TimerStatus.RINGING,
                endTime = baseNowMs - 1_000L,
                remaining = 0L,
                updatedAt = baseNowMs + 3_000L,
            ),
            timer(
                id = "paused-new",
                status = TimerStatus.PAUSED,
                endTime = null,
                remaining = 90_000L,
                updatedAt = baseNowMs + 5_000L,
            ),
            timer(
                id = "running-soon",
                status = TimerStatus.RUNNING,
                endTime = baseNowMs + 120_000L,
                updatedAt = baseNowMs + 4_000L,
            ),
            timer(
                id = "ringing-early",
                status = TimerStatus.RINGING,
                endTime = baseNowMs - 5_000L,
                remaining = 0L,
                updatedAt = baseNowMs + 1_000L,
            ),
        )
        val recentTimers = (1..7).map { index ->
            timer(
                id = "recent-$index",
                status = if (index % 2 == 0) TimerStatus.DISMISSED else TimerStatus.CANCELLED,
                endTime = null,
                remaining = 0L,
                updatedAt = baseNowMs + index * 10_000L,
            )
        }

        val rows = TimerWidgetItemPlanner.plan(
            activeTimers = activeTimers,
            recentTimers = recentTimers,
        )

        assertEquals(
            listOf(
                "ringing-early",
                "ringing-late",
                "running-soon",
                "running-late",
                "paused-new",
                "paused-old",
                "recent-7",
                "recent-6",
                "recent-5",
                "recent-4",
                "recent-3",
            ),
            rows.map { it.timerId },
        )
        assertEquals(
            listOf(
                WidgetTimerRowKind.RINGING,
                WidgetTimerRowKind.RINGING,
                WidgetTimerRowKind.RUNNING,
                WidgetTimerRowKind.RUNNING,
                WidgetTimerRowKind.PAUSED,
                WidgetTimerRowKind.PAUSED,
                WidgetTimerRowKind.RECENT,
                WidgetTimerRowKind.RECENT,
                WidgetTimerRowKind.RECENT,
                WidgetTimerRowKind.RECENT,
                WidgetTimerRowKind.RECENT,
            ),
            rows.map { it.kind },
        )
    }

    @Test
    fun plan_insertingMidDurationRunningTimerPlacesItSecond() {
        val shortTimer = timer(
            id = "short",
            status = TimerStatus.RUNNING,
            originalDuration = 120_000L,
            endTime = baseNowMs + 120_000L,
            updatedAt = baseNowMs,
        )
        val longTimer = timer(
            id = "long",
            status = TimerStatus.RUNNING,
            originalDuration = 600_000L,
            endTime = baseNowMs + 600_000L,
            updatedAt = baseNowMs + 1_000L,
        )
        val midTimer = timer(
            id = "mid",
            status = TimerStatus.RUNNING,
            originalDuration = 300_000L,
            endTime = baseNowMs + 300_000L,
            updatedAt = baseNowMs + 2_000L,
        )

        val rows = TimerWidgetItemPlanner.plan(
            activeTimers = listOf(shortTimer, longTimer, midTimer),
            recentTimers = emptyList(),
        )

        assertEquals(listOf("short", "mid", "long"), rows.map { it.timerId })
    }

    @Test
    fun plan_showsRecentAtTopWhenNoActiveTimersExistAndFiltersZeroDurationTombstones() {
        val recentTimers = listOf(
            timer(
                id = "tombstone",
                status = TimerStatus.DISMISSED,
                originalDuration = 0L,
                remaining = 0L,
                endTime = null,
                updatedAt = baseNowMs + 90_000L,
            ),
            timer(
                id = "r1",
                status = TimerStatus.DISMISSED,
                originalDuration = 60_000L,
                remaining = 0L,
                endTime = null,
                updatedAt = baseNowMs + 10_000L,
            ),
            timer(
                id = "r2",
                status = TimerStatus.CANCELLED,
                originalDuration = 180_000L,
                remaining = 0L,
                endTime = null,
                updatedAt = baseNowMs + 20_000L,
            ),
            timer(
                id = "r3",
                status = TimerStatus.DISMISSED,
                originalDuration = 300_000L,
                remaining = 0L,
                endTime = null,
                updatedAt = baseNowMs + 30_000L,
            ),
            timer(
                id = "r4",
                status = TimerStatus.DISMISSED,
                originalDuration = 420_000L,
                remaining = 0L,
                endTime = null,
                updatedAt = baseNowMs + 40_000L,
            ),
            timer(
                id = "r5",
                status = TimerStatus.CANCELLED,
                originalDuration = 600_000L,
                remaining = 0L,
                endTime = null,
                updatedAt = baseNowMs + 50_000L,
            ),
            timer(
                id = "r6",
                status = TimerStatus.DISMISSED,
                originalDuration = 900_000L,
                remaining = 0L,
                endTime = null,
                updatedAt = baseNowMs + 60_000L,
            ),
        )

        val rows = TimerWidgetItemPlanner.plan(
            activeTimers = emptyList(),
            recentTimers = recentTimers,
        )

        assertEquals(listOf("r6", "r5", "r4", "r3", "r2"), rows.map { it.timerId })
        assertTrue(rows.all { it.kind == WidgetTimerRowKind.RECENT })
    }

    @Test
    fun plan_returnsEmptyListWhenNoActiveOrRecentTimersExist() {
        val rows = TimerWidgetItemPlanner.plan(
            activeTimers = emptyList(),
            recentTimers = emptyList(),
        )
        assertTrue(rows.isEmpty())
    }

    @Test
    fun plan_handlesDuplicateLabelsUniquelyByTimerIdAndRowKind() {
        val runningA = timer(
            id = "laundry-1",
            label = "Laundry",
            status = TimerStatus.RUNNING,
            endTime = baseNowMs + 100_000L,
            updatedAt = baseNowMs + 1_000L,
        )
        val runningB = timer(
            id = "laundry-2",
            label = "Laundry",
            status = TimerStatus.RUNNING,
            endTime = baseNowMs + 200_000L,
            updatedAt = baseNowMs + 2_000L,
        )
        val recentA = timer(
            id = "laundry-3",
            label = "Laundry",
            status = TimerStatus.DISMISSED,
            remaining = 0L,
            endTime = null,
            updatedAt = baseNowMs + 3_000L,
        )

        val rows = TimerWidgetItemPlanner.plan(
            activeTimers = listOf(runningB, runningA),
            recentTimers = listOf(recentA),
        )

        assertEquals(listOf("laundry-1", "laundry-2", "laundry-3"), rows.map { it.timerId })
        assertEquals(listOf("Laundry", "Laundry", "Laundry"), rows.map { it.timer.label })

        val stableIds = rows.map(TimerWidgetItemPlanner::stableItemId)
        assertEquals(3, stableIds.toSet().size)

        val ringingTransitionId = TimerWidgetItemPlanner.stableItemId(
            WidgetTimerRow(
                timer = runningA.copy(status = TimerStatus.RINGING, endTimeEpochMs = null),
                kind = WidgetTimerRowKind.RINGING,
            ),
        )
        assertNotEquals(stableIds.first(), ringingTransitionId)
    }

    @Test
    fun computeRemainingMs_respectsStatusAndClampsAtZero() {
        val running = timer(
            id = "run",
            status = TimerStatus.RUNNING,
            remaining = 50_000L,
            endTime = baseNowMs + 45_000L,
        )
        val expiredRunning = timer(
            id = "run-exp",
            status = TimerStatus.RUNNING,
            remaining = 50_000L,
            endTime = baseNowMs - 1_000L,
        )
        val paused = timer(
            id = "pause",
            status = TimerStatus.PAUSED,
            remaining = 32_000L,
            endTime = null,
        )
        val ringing = timer(
            id = "ring",
            status = TimerStatus.RINGING,
            remaining = 0L,
            endTime = null,
        )

        assertEquals(45_000L, TimerWidgetItemPlanner.computeRemainingMs(running, baseNowMs))
        assertEquals(0L, TimerWidgetItemPlanner.computeRemainingMs(expiredRunning, baseNowMs))
        assertEquals(32_000L, TimerWidgetItemPlanner.computeRemainingMs(paused, baseNowMs))
        assertEquals(0L, TimerWidgetItemPlanner.computeRemainingMs(ringing, baseNowMs))
    }

    @Test
    fun computeChronometerBaseElapsedMs_computesOffsetAndClampsOverdueToElapsedRealtime() {
        val running = timer(
            id = "run",
            status = TimerStatus.RUNNING,
            originalDuration = 600_000L,
            remaining = 600_000L,
            endTime = baseNowMs + 252_000L,
        )

        val initialBase = TimerWidgetItemPlanner.computeChronometerBaseElapsedMs(
            timer = running,
            nowEpochMs = baseNowMs,
            nowElapsedRealtimeMs = 50_000L,
        )
        assertEquals(302_000L, initialBase)

        val laterBase = TimerWidgetItemPlanner.computeChronometerBaseElapsedMs(
            timer = running,
            nowEpochMs = baseNowMs + 10_000L,
            nowElapsedRealtimeMs = 60_000L,
        )
        assertEquals(302_000L, laterBase)

        val overdue = running.copy(endTimeEpochMs = baseNowMs - 5_000L)
        assertEquals(
            75_000L,
            TimerWidgetItemPlanner.computeChronometerBaseElapsedMs(
                timer = overdue,
                nowEpochMs = baseNowMs,
                nowElapsedRealtimeMs = 75_000L,
            ),
        )
    }

    @Test
    fun notificationAndWidgetBridge_delegatesToBothNotificationBridgeAndRefresher() {
        var syncedTimers: List<ActiveTimerEntity>? = null
        var refreshCount = 0
        val delegate = object : TimerNotificationBridge {
            override fun syncActiveTimerNotifications(activeTimers: List<ActiveTimerEntity>) {
                syncedTimers = activeTimers
            }
        }
        val refresher = object : PhoneWidgetRefresher {
            override fun refreshWidgets() {
                refreshCount++
            }
        }
        val bridge = PhoneTimerNotificationAndWidgetBridge(
            notificationBridge = delegate,
            widgetRefresher = refresher,
        )
        val sample = listOf(timer(id = "t1", status = TimerStatus.RUNNING))

        bridge.syncActiveTimerNotifications(sample)

        assertEquals(sample, syncedTimers)
        assertEquals(1, refreshCount)
    }

    private fun timer(
        id: String,
        label: String = "Timer $id",
        status: TimerStatus,
        originalDuration: Long = 300_000L,
        remaining: Long = originalDuration,
        endTime: Long? = baseNowMs + originalDuration,
        updatedAt: Long = baseNowMs,
    ): ActiveTimerEntity = ActiveTimerEntity(
        timerId = id,
        presetId = null,
        label = label,
        originalDurationMs = originalDuration,
        remainingMs = remaining,
        endTimeEpochMs = endTime,
        status = status,
        soundId = null,
        originDevice = DeviceOrigin.PHONE,
        updatedAtEpochMs = updatedAt,
    )
}
