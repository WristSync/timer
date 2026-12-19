package com.dev.wristsynctimer.shared.database

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.dev.wristsynctimer.shared.model.DeviceOrigin
import com.dev.wristsynctimer.shared.model.TimerStatus
import com.dev.wristsynctimer.shared.timer.TimerConflictResolver
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ActiveTimerDaoTest {

    private lateinit var database: WristSyncDatabase
    private lateinit var dao: ActiveTimerDao

    private val baseNowMs = 10_000_000_000L
    private val cutoffMs = baseNowMs - TimerConflictResolver.TOMBSTONE_RETENTION_MS

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            WristSyncDatabase::class.java,
        ).allowMainThreadQueries().build()
        dao = database.activeTimerDao()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun observeRecentTimers_returnsUpToLimitTerminalTimersOrderedNewestFirst() = runTest {
        val activeRows = listOf(
            timer(id = "running", status = TimerStatus.RUNNING, updatedAt = baseNowMs + 100L),
            timer(id = "paused", status = TimerStatus.PAUSED, endTime = null, updatedAt = baseNowMs + 200L),
            timer(id = "ringing", status = TimerStatus.RINGING, remaining = 0L, endTime = null, updatedAt = baseNowMs + 300L),
        )
        val syntheticZeroDuration = timer(
            id = "synthetic-dismiss",
            status = TimerStatus.DISMISSED,
            originalDuration = 0L,
            remaining = 0L,
            endTime = null,
            updatedAt = baseNowMs + 400L,
        )
        val completedRows = (1..7).map { index ->
            timer(
                id = "done-$index",
                status = if (index % 2 == 0) TimerStatus.DISMISSED else TimerStatus.CANCELLED,
                remaining = 0L,
                endTime = null,
                updatedAt = baseNowMs + index * 1_000L,
            )
        }
        dao.upsertAll(activeRows + syntheticZeroDuration + completedRows)

        val recent = dao.observeRecentTimers().first()
        assertEquals(
            listOf("done-7", "done-6", "done-5", "done-4", "done-3"),
            recent.map { it.timerId },
        )

        dao.upsert(
            timer(
                id = "done-8",
                status = TimerStatus.DISMISSED,
                remaining = 0L,
                endTime = null,
                updatedAt = baseNowMs + 8_000L,
            ),
        )

        val updatedRecent = dao.observeRecentTimers().first()
        assertEquals(
            listOf("done-8", "done-7", "done-6", "done-5", "done-4"),
            updatedRecent.map { it.timerId },
        )
    }

    @Test
    fun pruneExpiredTombstones_retainsFiveMostRecentEvenWhenOlderThan48HoursAndPrunesSixthPlus() =
        runTest {
            val expiredRealRows = (1..7).map { index ->
                timer(
                    id = "expired-$index",
                    status = if (index % 2 == 0) TimerStatus.DISMISSED else TimerStatus.CANCELLED,
                    remaining = 0L,
                    endTime = null,
                    updatedAt = cutoffMs - (8 - index) * 1_000L,
                )
            }
            val oldRunning = timer(
                id = "old-running",
                status = TimerStatus.RUNNING,
                updatedAt = cutoffMs - 100_000L,
            )
            val expiredSynthetic = timer(
                id = "expired-synthetic",
                status = TimerStatus.DISMISSED,
                originalDuration = 0L,
                remaining = 0L,
                endTime = null,
                updatedAt = cutoffMs - 500L,
            )
            dao.upsertAll(expiredRealRows + oldRunning + expiredSynthetic)

            val prunedCount = dao.pruneExpiredTombstones(cutoffMs)
            assertEquals(3, prunedCount)

            val remainingIds = dao.getAllIncludingTombstones().map { it.timerId }.toSet()
            assertEquals(
                setOf(
                    "expired-7",
                    "expired-6",
                    "expired-5",
                    "expired-4",
                    "expired-3",
                    "old-running",
                ),
                remainingIds,
            )
        }

    @Test
    fun pruneExpiredTombstones_retainsAllNonExpiredTombstonesBeyondFive() = runTest {
        val freshRows = (1..8).map { index ->
            timer(
                id = "fresh-$index",
                status = if (index % 2 == 0) TimerStatus.DISMISSED else TimerStatus.CANCELLED,
                remaining = 0L,
                endTime = null,
                updatedAt = cutoffMs + (index - 1) * 1_000L,
            )
        }
        dao.upsertAll(freshRows)

        val prunedCount = dao.pruneExpiredTombstones(cutoffMs)
        assertEquals(0, prunedCount)
        assertEquals(8, dao.getAllIncludingTombstones().size)
    }

    @Test
    fun pruneExpiredTombstones_prunesExpiredRowsBeyondFiveWhenMixedWithFreshTombstones() =
        runTest {
            val freshRows = (1..3).map { index ->
                timer(
                    id = "fresh-$index",
                    status = TimerStatus.DISMISSED,
                    remaining = 0L,
                    endTime = null,
                    updatedAt = cutoffMs + index * 1_000L,
                )
            }
            val expiredRows = (1..4).map { index ->
                timer(
                    id = "expired-$index",
                    status = TimerStatus.CANCELLED,
                    remaining = 0L,
                    endTime = null,
                    updatedAt = cutoffMs - (5 - index) * 1_000L,
                )
            }
            dao.upsertAll(freshRows + expiredRows)

            val prunedCount = dao.pruneExpiredTombstones(cutoffMs)
            assertEquals(2, prunedCount)

            val remainingIds = dao.getAllIncludingTombstones().map { it.timerId }.toSet()
            assertEquals(
                setOf("fresh-1", "fresh-2", "fresh-3", "expired-4", "expired-3"),
                remainingIds,
            )
            assertTrue("expired-1" !in remainingIds)
            assertTrue("expired-2" !in remainingIds)
        }

    private fun timer(
        id: String,
        status: TimerStatus,
        originalDuration: Long = 60_000L,
        remaining: Long = originalDuration,
        endTime: Long? = baseNowMs + originalDuration,
        updatedAt: Long,
    ): ActiveTimerEntity = ActiveTimerEntity(
        timerId = id,
        presetId = null,
        label = "Timer $id",
        originalDurationMs = originalDuration,
        remainingMs = remaining,
        endTimeEpochMs = endTime,
        status = status,
        soundId = null,
        originDevice = DeviceOrigin.PHONE,
        updatedAtEpochMs = updatedAt,
    )
}
