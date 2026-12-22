package com.dev.wristsynctimer.shared.timer

import com.dev.wristsynctimer.shared.database.ActiveTimerDao
import com.dev.wristsynctimer.shared.database.ActiveTimerEntity
import com.dev.wristsynctimer.shared.database.TimerPresetEntity
import com.dev.wristsynctimer.shared.model.DeviceOrigin
import com.dev.wristsynctimer.shared.model.TimerStatus
import com.dev.wristsynctimer.shared.sync.TimerActionPayload
import com.dev.wristsynctimer.shared.sync.TimerSyncPublisher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalTimerControllerTest {

    private class FakeActiveTimerDao : ActiveTimerDao {
        private val rows = LinkedHashMap<String, ActiveTimerEntity>()
        private val flow = MutableStateFlow<List<ActiveTimerEntity>>(emptyList())

        override fun observeActiveTimers(): Flow<List<ActiveTimerEntity>> =
            flow.map { sortedActive(it) }

        override suspend fun getActiveTimers(): List<ActiveTimerEntity> =
            sortedActive(rows.values)

        override fun observeActiveTimerById(timerId: String): Flow<ActiveTimerEntity?> =
            flow.map { list -> list.find { it.timerId == timerId && it.status.isActive } }

        override suspend fun getById(timerId: String): ActiveTimerEntity? = rows[timerId]

        override suspend fun getAllIncludingTombstones(): List<ActiveTimerEntity> =
            rows.values.toList()

        override fun observeNextExpiringTimer(): Flow<ActiveTimerEntity?> =
            flow.map { list ->
                list.filter { it.status == TimerStatus.RUNNING && it.endTimeEpochMs != null }
                    .minByOrNull { it.endTimeEpochMs!! }
            }

        override suspend fun getNextExpiringTimer(): ActiveTimerEntity? =
            rows.values
                .filter { it.status == TimerStatus.RUNNING && it.endTimeEpochMs != null }
                .minByOrNull { it.endTimeEpochMs!! }

        override suspend fun upsert(timer: ActiveTimerEntity) {
            rows[timer.timerId] = timer
            emit()
        }

        override suspend fun upsertAll(timers: List<ActiveTimerEntity>) {
            for (timer in timers) {
                rows[timer.timerId] = timer
            }
            emit()
        }

        override fun observeRecentTimers(limit: Int): Flow<List<ActiveTimerEntity>> =
            flow.map { list ->
                list.filter { it.status.isTerminal && it.originalDurationMs > 0L }
                    .sortedWith(
                        compareByDescending<ActiveTimerEntity> { it.updatedAtEpochMs }
                            .thenByDescending { it.timerId },
                    )
                    .take(limit)
            }

        override suspend fun pruneExpiredTombstones(cutoffEpochMs: Long): Int {
            val retainedIds = rows.values
                .filter { it.status.isTerminal && it.originalDurationMs > 0L }
                .sortedWith(
                    compareByDescending<ActiveTimerEntity> { it.updatedAtEpochMs }
                        .thenByDescending { it.timerId },
                )
                .take(ActiveTimerDao.DEFAULT_RECENT_TIMERS_LIMIT)
                .mapTo(mutableSetOf()) { it.timerId }
            val toDelete = rows.values
                .filter {
                    it.status.isTerminal &&
                        it.updatedAtEpochMs < cutoffEpochMs &&
                        it.timerId !in retainedIds
                }
                .map { it.timerId }
            for (id in toDelete) {
                rows.remove(id)
            }
            if (toDelete.isNotEmpty()) emit()
            return toDelete.size
        }

        override suspend fun deleteById(timerId: String) {
            if (rows.remove(timerId) != null) emit()
        }

        private fun sortedActive(source: Collection<ActiveTimerEntity>): List<ActiveTimerEntity> =
            source.filter { it.status.isActive }.sortedWith(
                compareBy<ActiveTimerEntity>(
                    {
                        when (it.status) {
                            TimerStatus.RINGING -> 0
                            TimerStatus.RUNNING -> 1
                            else -> 2
                        }
                    },
                    { it.endTimeEpochMs ?: Long.MAX_VALUE },
                    { -it.updatedAtEpochMs },
                ),
            )

        private fun emit() {
            flow.value = rows.values.toList()
        }
    }

    private class FakeAlarmScheduler : TimerAlarmScheduler {
        val scheduled = LinkedHashMap<String, Long>()
        val cancelled = mutableListOf<String>()

        override fun canScheduleExactAlarms(): Boolean = true

        override fun scheduleTimerAlarm(
            timerId: String,
            triggerAtEpochMs: Long,
        ): ExactAlarmScheduleResult {
            scheduled[timerId] = triggerAtEpochMs
            return ExactAlarmScheduleResult.SCHEDULED_EXACT
        }

        override fun cancelTimerAlarm(timerId: String) {
            cancelled.add(timerId)
            scheduled.remove(timerId)
        }
    }

    private class FakeRingingController : TimerRingingController {
        data class StartCall(val timerId: String, val totalRingingCount: Int)
        data class RecoveryCall(
            val timerId: String,
            val totalRingingCount: Int,
            val isBootCompleted: Boolean,
        )

        val starts = mutableListOf<StartCall>()
        val updates = mutableListOf<StartCall>()
        val recoveries = mutableListOf<RecoveryCall>()
        var stopCount: Int = 0

        override fun startRinging(timer: ActiveTimerEntity, totalRingingCount: Int) {
            starts.add(StartCall(timer.timerId, totalRingingCount))
        }

        override fun updateRinging(primaryTimer: ActiveTimerEntity, totalRingingCount: Int) {
            updates.add(StartCall(primaryTimer.timerId, totalRingingCount))
        }

        override fun startRingingAfterRecovery(
            primaryTimer: ActiveTimerEntity,
            totalRingingCount: Int,
            isBootCompleted: Boolean,
        ) {
            recoveries.add(RecoveryCall(primaryTimer.timerId, totalRingingCount, isBootCompleted))
        }

        override fun stopRinging() {
            stopCount += 1
        }
    }

    private class FakeNotificationBridge : TimerNotificationBridge {
        var lastSynced: List<ActiveTimerEntity> = emptyList()
        var syncCalls: Int = 0

        override fun syncActiveTimerNotifications(activeTimers: List<ActiveTimerEntity>) {
            lastSynced = activeTimers
            syncCalls += 1
        }
    }

    private class FakeSyncPublisher : TimerSyncPublisher {
        val publishedActions = mutableListOf<TimerActionPayload>()

        override suspend fun publishLocalAction(action: TimerActionPayload) {
            publishedActions.add(action)
        }

        override suspend fun publishStateSnapshot(force: Boolean) = Unit
    }

    private fun fixture(initialNow: Long = 1_700_000_000_000L): Fixture {
        var now = initialNow
        var seq = 0
        val dao = FakeActiveTimerDao()
        val alarms = FakeAlarmScheduler()
        val ringing = FakeRingingController()
        val notifications = FakeNotificationBridge()
        val syncPublisher = FakeSyncPublisher()
        val resolver = TimerConflictResolver(uuidProvider = { "uuid-${++seq}" })
        val controller = LocalTimerController(
            activeTimerDao = dao,
            deviceOrigin = DeviceOrigin.PHONE,
            alarmScheduler = alarms,
            ringingController = ringing,
            notificationBridge = notifications,
            conflictResolver = resolver,
            clock = { now },
            syncPublisher = syncPublisher,
        )
        return Fixture(
            controller = controller,
            dao = dao,
            alarms = alarms,
            ringing = ringing,
            notifications = notifications,
            syncPublisher = syncPublisher,
            setNow = { now = it },
            getNow = { now },
        )
    }

    private data class Fixture(
        val controller: LocalTimerController,
        val dao: FakeActiveTimerDao,
        val alarms: FakeAlarmScheduler,
        val ringing: FakeRingingController,
        val notifications: FakeNotificationBridge,
        val syncPublisher: FakeSyncPublisher,
        val setNow: (Long) -> Unit,
        val getNow: () -> Long,
    )

    @Test
    fun startTimerAndStartPreset_allowDuplicateLabelsWithDistinctUuids() = runBlocking {
        val f = fixture()
        val preset = TimerPresetEntity(
            presetId = "preset-1",
            label = "Laundry",
            durationMs = 600_000L,
            soundId = "sound-1",
            isFavorite = true,
            updatedAtEpochMs = f.getNow(),
        )

        val first = f.controller.startPreset(preset)
        val second = f.controller.startTimer(label = "Laundry", durationMs = 600_000L)

        assertNotEquals(first.timerId, second.timerId)
        assertEquals("Laundry", first.label)
        assertEquals("Laundry", second.label)
        assertEquals("preset-1", first.presetId)
        assertEquals("sound-1", first.soundId)
        assertNull(second.presetId)
        assertEquals(f.getNow() + 600_000L, f.alarms.scheduled[first.timerId])
        assertEquals(f.getNow() + 600_000L, f.alarms.scheduled[second.timerId])
        assertEquals(2, f.notifications.lastSynced.size)
    }

    @Test
    fun pauseAndResume_updatesRoomAndAlarms() = runBlocking {
        val f = fixture(1_000_000L)
        val started = f.controller.startTimer(label = "Pasta", durationMs = 300_000L)

        f.setNow(1_050_000L)
        val paused = f.controller.pauseTimer(started.timerId)
        assertNotNull(paused)
        assertEquals(TimerStatus.PAUSED, paused!!.status)
        assertEquals(250_000L, paused.remainingMs)
        assertNull(paused.endTimeEpochMs)
        assertNull(f.alarms.scheduled[started.timerId])
        assertTrue(f.alarms.cancelled.contains(started.timerId))

        f.setNow(1_100_000L)
        val resumed = f.controller.resumeTimer(started.timerId)
        assertNotNull(resumed)
        assertEquals(TimerStatus.RUNNING, resumed!!.status)
        assertEquals(1_350_000L, resumed.endTimeEpochMs)
        assertEquals(1_350_000L, f.alarms.scheduled[started.timerId])
    }

    @Test
    fun resume_withZeroRemainingTransitionsStraightToRinging() = runBlocking {
        val f = fixture(1_000_000L)
        val paused = ActiveTimerEntity(
            timerId = "paused-zero",
            label = "Done",
            originalDurationMs = 60_000L,
            remainingMs = 0L,
            endTimeEpochMs = null,
            status = TimerStatus.PAUSED,
            originDevice = DeviceOrigin.PHONE,
            updatedAtEpochMs = 999_000L,
        )
        f.dao.upsert(paused)

        val result = f.controller.resumeTimer("paused-zero")
        assertNotNull(result)
        assertEquals(TimerStatus.RINGING, result!!.status)
        assertEquals(listOf(FakeRingingController.StartCall("paused-zero", 1)), f.ringing.starts)
        assertTrue(f.alarms.scheduled.isEmpty())
    }

    @Test
    fun restartTimer_allocatesFreshUuidAndStopsRingingOnlyWhenNoneRemain() = runBlocking {
        val f = fixture(1_000_000L)
        val timerA = f.controller.startTimer("One", 60_000L)
        val timerB = f.controller.startTimer("Two", 60_000L)

        f.setNow(1_060_000L)
        f.controller.onTimerExpired(timerA.timerId)
        f.setNow(1_065_000L)
        f.controller.onTimerExpired(timerB.timerId)

        // Restarting timerA while timerB is still ringing keeps ringing alive on timerB.
        f.setNow(1_070_000L)
        val restartA = f.controller.restartTimer(timerA.timerId)
        assertNotNull(restartA)
        assertNotEquals(timerA.timerId, restartA!!.restartedTimer.timerId)
        assertEquals(TimerStatus.DISMISSED, restartA.terminatedPrevious.status)
        assertEquals(TimerStatus.RUNNING, restartA.restartedTimer.status)
        assertEquals(0, f.ringing.stopCount)
        assertEquals(listOf(FakeRingingController.StartCall(timerB.timerId, 1)), f.ringing.updates)
        assertEquals(1_130_000L, f.alarms.scheduled[restartA.restartedTimer.timerId])

        // Restarting the last ringing timer stops RingingService.
        f.setNow(1_075_000L)
        val restartB = f.controller.restartTimer(timerB.timerId)
        assertNotNull(restartB)
        assertEquals(1, f.ringing.stopCount)
        assertEquals(TimerStatus.DISMISSED, f.dao.getById(timerB.timerId)?.status)
    }

    @Test
    fun dismissTimer_retainsTombstoneAndManagesRingingLifecycle() = runBlocking {
        val f = fixture(1_000_000L)
        val timerA = f.controller.startTimer("A", 30_000L)
        val timerB = f.controller.startTimer("B", 30_000L)

        f.setNow(1_030_000L)
        f.controller.onTimerExpired(timerA.timerId)
        f.setNow(1_035_000L)
        f.controller.onTimerExpired(timerB.timerId)

        f.setNow(1_040_000L)
        val dismissedB = f.controller.dismissTimer(timerB.timerId)
        assertEquals(TimerStatus.DISMISSED, dismissedB?.status)
        assertEquals(TimerStatus.DISMISSED, f.dao.getById(timerB.timerId)?.status)
        assertEquals(listOf(timerA.timerId), f.controller.getActiveTimers().map { it.timerId })
        assertEquals(0, f.ringing.stopCount)
        assertEquals(listOf(FakeRingingController.StartCall(timerA.timerId, 1)), f.ringing.updates)

        f.setNow(1_045_000L)
        f.controller.dismissTimer(timerA.timerId)
        assertTrue(f.controller.getActiveTimers().isEmpty())
        assertEquals(1, f.ringing.stopCount)
    }

    @Test
    fun onTimerExpired_handlesNormalOverlapEarlyFireBootHandoffAndIgnoredStates() = runBlocking {
        val f = fixture(1_000_000L)
        val running = f.controller.startTimer("Main", 60_000L)

        // Early fire (> 1500ms before target) reschedules instead of ringing.
        f.setNow(1_050_000L)
        val earlyOutcome = f.controller.onTimerExpired(running.timerId)
        assertTrue(earlyOutcome is TimerExpirationOutcome.Rescheduled)
        assertTrue(f.ringing.starts.isEmpty())

        // Normal expiration transitions to RINGING.
        f.setNow(1_060_000L)
        val expireOutcome = f.controller.onTimerExpired(running.timerId)
        assertTrue(expireOutcome is TimerExpirationOutcome.StartedRinging)
        assertEquals(1, f.ringing.starts.size)
        assertEquals(FakeRingingController.StartCall(running.timerId, 1), f.ringing.starts.last())

        // Already-ringing boot handoff starts ringing service without error.
        val handoffOutcome = f.controller.onTimerExpired(running.timerId)
        assertTrue(handoffOutcome is TimerExpirationOutcome.StartedRinging)
        assertEquals(2, f.ringing.starts.size)

        // Overlap: a second timer expiring starts ringing with totalRingingCount = 2.
        val second = f.controller.startTimer("Second", 10_000L)
        f.setNow(1_070_000L)
        f.controller.onTimerExpired(second.timerId)
        assertEquals(FakeRingingController.StartCall(second.timerId, 2), f.ringing.starts.last())

        // Paused, dismissed, and missing timers are ignored.
        val paused = f.controller.startTimer("Paused", 60_000L)
        f.controller.pauseTimer(paused.timerId)
        assertEquals(TimerExpirationOutcome.Ignored, f.controller.onTimerExpired(paused.timerId))
        f.controller.dismissTimer(paused.timerId)
        assertEquals(TimerExpirationOutcome.Ignored, f.controller.onTimerExpired(paused.timerId))
        assertEquals(TimerExpirationOutcome.Ignored, f.controller.onTimerExpired("missing-id"))
    }

    @Test
    fun recoverAfterBootOrClockChange_prunesTombstonesSchedulesFutureAndRingsExpired() = runBlocking {
        val now = 2_000_000_000L
        val f = fixture(now)
        val oldTombstone = ActiveTimerEntity(
            timerId = "old-tombstone",
            label = "Old",
            originalDurationMs = 60_000L,
            remainingMs = 0L,
            endTimeEpochMs = null,
            status = TimerStatus.DISMISSED,
            originDevice = DeviceOrigin.PHONE,
            updatedAtEpochMs = now - TimerConflictResolver.TOMBSTONE_RETENTION_MS - 1L,
        )
        val recentTombstones = (1..5).map { index ->
            oldTombstone.copy(
                timerId = "recent-tombstone-$index",
                updatedAtEpochMs = now - TimerConflictResolver.TOMBSTONE_RETENTION_MS + index * 1_000L,
            )
        }
        val futureRunning = ActiveTimerEntity(
            timerId = "future",
            label = "Future",
            originalDurationMs = 600_000L,
            remainingMs = 600_000L,
            endTimeEpochMs = now + 300_000L,
            status = TimerStatus.RUNNING,
            originDevice = DeviceOrigin.PHONE,
            updatedAtEpochMs = now - 300_000L,
        )
        val expiredRunning = ActiveTimerEntity(
            timerId = "expired",
            label = "Expired",
            originalDurationMs = 120_000L,
            remainingMs = 120_000L,
            endTimeEpochMs = now - 5_000L,
            status = TimerStatus.RUNNING,
            originDevice = DeviceOrigin.WEAR,
            updatedAtEpochMs = now - 125_000L,
        )
        f.dao.upsertAll(listOf(oldTombstone, futureRunning, expiredRunning) + recentTombstones)

        val outcome = f.controller.recoverAfterBootOrClockChange(isBootCompleted = true)

        assertEquals(1, outcome.prunedTombstoneCount)
        assertNull(f.dao.getById("old-tombstone"))
        for (index in 1..5) {
            assertNotNull(f.dao.getById("recent-tombstone-$index"))
        }
        assertEquals(1, outcome.scheduledCount)
        assertEquals(now + 300_000L, f.alarms.scheduled["future"])
        assertEquals(1, outcome.expiredTriggeredCount)
        assertEquals(1, outcome.totalRingingCount)
        assertEquals("expired", outcome.primaryRingingTimerId)
        assertEquals(TimerStatus.RINGING, f.dao.getById("expired")?.status)
        assertEquals(
            listOf(FakeRingingController.RecoveryCall("expired", 1, true)),
            f.ringing.recoveries,
        )
    }

    @Test
    fun recoverAfterBootOrClockChange_stopsRingingWhenNoneAreRinging() = runBlocking {
        val now = 2_000_000_000L
        val f = fixture(now)
        val future = f.controller.startTimer("Future", 120_000L)
        f.alarms.scheduled.clear()

        val outcome = f.controller.recoverAfterBootOrClockChange(isBootCompleted = false)

        assertEquals(1, outcome.scheduledCount)
        assertEquals(0, outcome.expiredTriggeredCount)
        assertEquals(0, outcome.totalRingingCount)
        assertNull(outcome.primaryRingingTimerId)
        assertEquals(now + 120_000L, f.alarms.scheduled[future.timerId])
        assertEquals(1, f.ringing.stopCount)
    }

    @Test
    fun dismissAllRingingTimers_dismissesAllRingingStopsRingingOnceAndPreservesRunningTimers() =
        runBlocking {
            val f = fixture(1_000_000L)
            val timerA = f.controller.startTimer("A", 30_000L)
            val timerB = f.controller.startTimer("B", 35_000L)
            val timerC = f.controller.startTimer("C", 60_000L)

            f.setNow(1_030_000L)
            f.controller.onTimerExpired(timerA.timerId)
            f.setNow(1_035_000L)
            f.controller.onTimerExpired(timerB.timerId)
            f.syncPublisher.publishedActions.clear()

            f.setNow(1_040_000L)
            val dismissed = f.controller.dismissAllRingingTimers()

            assertEquals(setOf(timerA.timerId, timerB.timerId), dismissed.map { it.timerId }.toSet())
            assertTrue(dismissed.all { it.status == TimerStatus.DISMISSED })
            assertEquals(TimerStatus.DISMISSED, f.dao.getById(timerA.timerId)?.status)
            assertEquals(TimerStatus.DISMISSED, f.dao.getById(timerB.timerId)?.status)
            assertEquals(TimerStatus.RUNNING, f.dao.getById(timerC.timerId)?.status)
            assertEquals(1, f.ringing.stopCount)
            assertTrue(f.ringing.updates.isEmpty())
            assertEquals(listOf(timerC.timerId), f.notifications.lastSynced.map { it.timerId })

            val publishedDismisses = f.syncPublisher.publishedActions
                .filterIsInstance<TimerActionPayload.Dismiss>()
            assertEquals(
                setOf(timerA.timerId, timerB.timerId),
                publishedDismisses.map { it.timerId }.toSet(),
            )
            assertTrue(publishedDismisses.all { it.terminalStatus == TimerStatus.DISMISSED })

            val repeated = f.controller.dismissAllRingingTimers()
            assertTrue(repeated.isEmpty())
            assertEquals(2, f.ringing.stopCount)
        }
}
