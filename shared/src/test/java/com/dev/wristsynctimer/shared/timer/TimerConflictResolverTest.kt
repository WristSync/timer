package com.dev.wristsynctimer.shared.timer

import com.dev.wristsynctimer.shared.database.ActiveTimerEntity
import com.dev.wristsynctimer.shared.model.DeviceOrigin
import com.dev.wristsynctimer.shared.model.TimerStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TimerConflictResolverTest {
    private val baseTime = 1_700_000_000_000L

    private fun timer(
        timerId: String = "timer-1",
        presetId: String? = "preset-1",
        label: String = "Laundry",
        originalDurationMs: Long = 300_000L,
        remainingMs: Long = 180_000L,
        endTimeEpochMs: Long? = baseTime + 180_000L,
        status: TimerStatus = TimerStatus.RUNNING,
        soundId: String? = "sound-1",
        originDevice: String = DeviceOrigin.PHONE,
        updatedAtEpochMs: Long = baseTime,
    ): ActiveTimerEntity = ActiveTimerEntity(
        timerId = timerId,
        presetId = presetId,
        label = label,
        originalDurationMs = originalDurationMs,
        remainingMs = remainingMs,
        endTimeEpochMs = endTimeEpochMs,
        status = status,
        soundId = soundId,
        originDevice = originDevice,
        updatedAtEpochMs = updatedAtEpochMs,
    )

    @Test
    fun resolve_terminalStateAlwaysBeatsActiveStateRegardlessOfTimestamp() {
        val resolver = TimerConflictResolver()
        val terminalStatuses = listOf(TimerStatus.DISMISSED, TimerStatus.CANCELLED)
        val activeStatuses = listOf(TimerStatus.RUNNING, TimerStatus.PAUSED, TimerStatus.RINGING)

        for (terminalStatus in terminalStatuses) {
            for (activeStatus in activeStatuses) {
                val olderTerminal = timer(
                    status = terminalStatus,
                    endTimeEpochMs = null,
                    remainingMs = 0L,
                    updatedAtEpochMs = baseTime,
                )
                val newerActive = timer(
                    status = activeStatus,
                    updatedAtEpochMs = baseTime + 60_000L,
                )

                assertEquals(olderTerminal, resolver.resolve(olderTerminal, newerActive))
                assertEquals(olderTerminal, resolver.resolve(newerActive, olderTerminal))

                val newerTerminal = olderTerminal.copy(updatedAtEpochMs = baseTime + 120_000L)
                assertEquals(newerTerminal, resolver.resolve(newerTerminal, newerActive))
                assertEquals(newerTerminal, resolver.resolve(newerActive, newerTerminal))
            }
        }
    }

    @Test
    fun resolve_activeStatesUseLastWriteWins() {
        val resolver = TimerConflictResolver()
        val olderRunning = timer(
            status = TimerStatus.RUNNING,
            remainingMs = 120_000L,
            endTimeEpochMs = baseTime + 120_000L,
            updatedAtEpochMs = baseTime + 1_000L,
        )
        val newerPaused = timer(
            status = TimerStatus.PAUSED,
            remainingMs = 115_000L,
            endTimeEpochMs = null,
            originDevice = DeviceOrigin.WEAR,
            updatedAtEpochMs = baseTime + 5_000L,
        )

        assertEquals(newerPaused, resolver.resolve(olderRunning, newerPaused))
        assertEquals(newerPaused, resolver.resolve(newerPaused, olderRunning))
    }

    @Test
    fun resolve_terminalStatesUseLastWriteWins() {
        val resolver = TimerConflictResolver()
        val olderCancelled = timer(
            status = TimerStatus.CANCELLED,
            remainingMs = 0L,
            endTimeEpochMs = null,
            updatedAtEpochMs = baseTime + 1_000L,
        )
        val newerDismissed = timer(
            status = TimerStatus.DISMISSED,
            remainingMs = 0L,
            endTimeEpochMs = null,
            originDevice = DeviceOrigin.WEAR,
            updatedAtEpochMs = baseTime + 2_000L,
        )

        assertEquals(newerDismissed, resolver.resolve(olderCancelled, newerDismissed))
        assertEquals(newerDismissed, resolver.resolve(newerDismissed, olderCancelled))

        val newerCancelled = olderCancelled.copy(updatedAtEpochMs = baseTime + 3_000L)
        assertEquals(newerCancelled, resolver.resolve(newerCancelled, newerDismissed))
        assertEquals(newerCancelled, resolver.resolve(newerDismissed, newerCancelled))
    }

    @Test
    fun resolve_exactTimestampTieBreaksDeterministicallyAndCommutatively() {
        val resolver = TimerConflictResolver()

        val dismissed = timer(status = TimerStatus.DISMISSED, endTimeEpochMs = null, remainingMs = 0L)
        val cancelled = timer(status = TimerStatus.CANCELLED, endTimeEpochMs = null, remainingMs = 0L)
        assertEquals(dismissed, resolver.resolve(dismissed, cancelled))
        assertEquals(dismissed, resolver.resolve(cancelled, dismissed))

        val ringing = timer(status = TimerStatus.RINGING, remainingMs = 0L)
        val paused = timer(status = TimerStatus.PAUSED, endTimeEpochMs = null, remainingMs = 50_000L)
        val running = timer(status = TimerStatus.RUNNING, remainingMs = 50_000L)
        assertEquals(ringing, resolver.resolve(ringing, paused))
        assertEquals(ringing, resolver.resolve(paused, ringing))
        assertEquals(paused, resolver.resolve(paused, running))
        assertEquals(paused, resolver.resolve(running, paused))

        val phoneRunning = timer(status = TimerStatus.RUNNING, originDevice = DeviceOrigin.PHONE)
        val wearRunning = timer(status = TimerStatus.RUNNING, originDevice = DeviceOrigin.WEAR)
        assertEquals(phoneRunning, resolver.resolve(phoneRunning, wearRunning))
        assertEquals(phoneRunning, resolver.resolve(wearRunning, phoneRunning))

        val shorterRemaining = timer(remainingMs = 100_000L)
        val longerRemaining = timer(remainingMs = 150_000L)
        assertEquals(longerRemaining, resolver.resolve(shorterRemaining, longerRemaining))
        assertEquals(longerRemaining, resolver.resolve(longerRemaining, shorterRemaining))

        val nonNullEnd = timer(endTimeEpochMs = baseTime + 10_000L)
        val nullEnd = timer(endTimeEpochMs = null)
        assertEquals(nonNullEnd, resolver.resolve(nonNullEnd, nullEnd))
        assertEquals(nonNullEnd, resolver.resolve(nullEnd, nonNullEnd))

        val labelA = timer(label = "Alpha")
        val labelB = timer(label = "Beta")
        assertEquals(resolver.resolve(labelA, labelB), resolver.resolve(labelB, labelA))

        val presetNull = timer(presetId = null)
        val presetSet = timer(presetId = "preset-a")
        assertEquals(resolver.resolve(presetNull, presetSet), resolver.resolve(presetSet, presetNull))

        val soundNull = timer(soundId = null)
        val soundSet = timer(soundId = "sound-a")
        assertEquals(resolver.resolve(soundNull, soundSet), resolver.resolve(soundSet, soundNull))

        val shorterDuration = timer(originalDurationMs = 60_000L)
        val longerDuration = timer(originalDurationMs = 120_000L)
        assertEquals(longerDuration, resolver.resolve(shorterDuration, longerDuration))
        assertEquals(longerDuration, resolver.resolve(longerDuration, shorterDuration))

        assertEquals(running, resolver.resolve(running, running))
    }

    @Test(expected = IllegalArgumentException::class)
    fun resolve_mismatchedTimerIdsThrows() {
        val resolver = TimerConflictResolver()
        resolver.resolve(timer(timerId = "timer-a"), timer(timerId = "timer-b"))
    }

    @Test
    fun resolveIncoming_handlesNullAndExistingLocalTimer() {
        val resolver = TimerConflictResolver()
        val remote = timer(status = TimerStatus.RUNNING, updatedAtEpochMs = baseTime + 10_000L)
        assertEquals(remote, resolver.resolveIncoming(existingLocal = null, incomingRemote = remote))

        val localTombstone = timer(
            status = TimerStatus.DISMISSED,
            remainingMs = 0L,
            endTimeEpochMs = null,
            updatedAtEpochMs = baseTime,
        )
        assertEquals(localTombstone, resolver.resolveIncoming(localTombstone, remote))
    }

    @Test
    fun mergeTimers_handlesDisjointDuplicateLabelsAndUnexpiredTombstones() {
        val resolver = TimerConflictResolver()
        val laundryOne = timer(timerId = "uuid-1", label = "Laundry", updatedAtEpochMs = baseTime)
        val laundryTwo = timer(timerId = "uuid-2", label = "Laundry", updatedAtEpochMs = baseTime + 1_000L)
        val overlappingLocal = timer(
            timerId = "uuid-3",
            label = "Tea",
            status = TimerStatus.DISMISSED,
            remainingMs = 0L,
            endTimeEpochMs = null,
            updatedAtEpochMs = baseTime - 10_000L,
        )
        val overlappingRemote = timer(
            timerId = "uuid-3",
            label = "Tea",
            status = TimerStatus.RUNNING,
            updatedAtEpochMs = baseTime + 5_000L,
        )

        val merged = resolver.mergeTimers(
            localTimers = listOf(laundryOne, overlappingLocal),
            remoteTimers = listOf(laundryTwo, overlappingRemote),
            nowEpochMs = baseTime + 60_000L,
        ).associateBy { it.timerId }

        assertEquals(3, merged.size)
        assertEquals(laundryOne, merged["uuid-1"])
        assertEquals(laundryTwo, merged["uuid-2"])
        assertEquals(overlappingLocal, merged["uuid-3"])
    }

    @Test
    fun mergeTimers_expiredLocalTombstoneBlocksStaleRemoteActiveTimerWithoutRetainingTombstone() {
        val resolver = TimerConflictResolver()
        val now = baseTime + TimerConflictResolver.TOMBSTONE_RETENTION_MS + 10_000L
        val expiredLocalTombstone = timer(
            timerId = "uuid-expired",
            status = TimerStatus.DISMISSED,
            remainingMs = 0L,
            endTimeEpochMs = null,
            updatedAtEpochMs = baseTime,
        )
        val staleRemoteActive = timer(
            timerId = "uuid-expired",
            status = TimerStatus.RUNNING,
            updatedAtEpochMs = now,
        )
        val stillRunning = timer(
            timerId = "uuid-active",
            status = TimerStatus.RUNNING,
            updatedAtEpochMs = baseTime,
        )

        val merged = resolver.mergeTimers(
            localTimers = listOf(expiredLocalTombstone, stillRunning),
            remoteTimers = listOf(staleRemoteActive),
            nowEpochMs = now,
        )

        assertEquals(listOf(stillRunning), merged)
    }

    @Test
    fun generateTimerIdAndFreshTimerId_skipCollisions() {
        val sequence = ArrayDeque(listOf("", "existing-id", "existing-id", "fresh-uuid-2"))
        val resolver = TimerConflictResolver(uuidProvider = { sequence.removeFirst() })

        val fresh = resolver.generateFreshTimerId(excludingTimerId = "existing-id")
        assertEquals("fresh-uuid-2", fresh)

        val defaultResolver = TimerConflictResolver()
        val generated = defaultResolver.generateTimerId()
        assertTrue(generated.isNotBlank())
        assertNotEquals(generated, defaultResolver.generateFreshTimerId(generated))
    }

    @Test
    fun generateFreshTimerId_fallsBackWhenProviderAlwaysCollides() {
        val resolver = TimerConflictResolver(uuidProvider = { "stuck-id" })
        val fresh = resolver.generateFreshTimerId(excludingTimerId = "stuck-id")
        assertTrue(fresh.isNotBlank())
        assertNotEquals("stuck-id", fresh)
    }

    @Test(expected = IllegalArgumentException::class)
    fun generateTimerId_rejectsBlankUuid() {
        val resolver = TimerConflictResolver(uuidProvider = { "   " })
        resolver.generateTimerId()
    }

    @Test
    fun createRestartTransition_fromRingingUsesDismissedAndFreshUuid() {
        val ids = ArrayDeque(listOf("old-id", "restarted-id"))
        val resolver = TimerConflictResolver(uuidProvider = { ids.removeFirst() })
        val ringing = timer(
            timerId = "old-id",
            presetId = "preset-tea",
            label = "Tea",
            originalDurationMs = 240_000L,
            remainingMs = 0L,
            endTimeEpochMs = baseTime - 5_000L,
            status = TimerStatus.RINGING,
            soundId = "sound-chime",
            originDevice = DeviceOrigin.PHONE,
            updatedAtEpochMs = baseTime - 5_000L,
        )

        val restartTime = baseTime + 2_000L
        val result = resolver.createRestartTransition(
            previousTimer = ringing,
            restartedAtEpochMs = restartTime,
            originDevice = DeviceOrigin.WEAR,
        )

        assertEquals("old-id", result.terminatedPrevious.timerId)
        assertEquals(TimerStatus.DISMISSED, result.terminatedPrevious.status)
        assertEquals(0L, result.terminatedPrevious.remainingMs)
        assertNull(result.terminatedPrevious.endTimeEpochMs)
        assertEquals(restartTime, result.terminatedPrevious.updatedAtEpochMs)

        assertEquals("restarted-id", result.restartedTimer.timerId)
        assertNotEquals(ringing.timerId, result.restartedTimer.timerId)
        assertEquals("preset-tea", result.restartedTimer.presetId)
        assertEquals("Tea", result.restartedTimer.label)
        assertEquals(240_000L, result.restartedTimer.originalDurationMs)
        assertEquals(240_000L, result.restartedTimer.remainingMs)
        assertEquals(restartTime + 240_000L, result.restartedTimer.endTimeEpochMs)
        assertEquals(TimerStatus.RUNNING, result.restartedTimer.status)
        assertEquals("sound-chime", result.restartedTimer.soundId)
        assertEquals(DeviceOrigin.WEAR, result.restartedTimer.originDevice)
        assertEquals(restartTime, result.restartedTimer.updatedAtEpochMs)

        val merged = resolver.mergeTimers(
            localTimers = listOf(result.terminatedPrevious, result.restartedTimer),
            remoteTimers = listOf(ringing),
            nowEpochMs = restartTime + 1_000L,
        ).associateBy { it.timerId }

        assertEquals(TimerStatus.DISMISSED, merged["old-id"]?.status)
        assertEquals(TimerStatus.RUNNING, merged["restarted-id"]?.status)
    }

    @Test
    fun createRestartTransition_fromRunningAndPausedUsesCancelled() {
        val ids = ArrayDeque(listOf("fresh-1", "fresh-2"))
        val resolver = TimerConflictResolver(uuidProvider = { ids.removeFirst() })

        val runningResult = resolver.createRestartTransition(
            previousTimer = timer(timerId = "run-1", status = TimerStatus.RUNNING),
            restartedAtEpochMs = baseTime + 1_000L,
            originDevice = DeviceOrigin.PHONE,
        )
        assertEquals(TimerStatus.CANCELLED, runningResult.terminatedPrevious.status)
        assertEquals("fresh-1", runningResult.restartedTimer.timerId)

        val pausedResult = resolver.createRestartTransition(
            previousTimer = timer(timerId = "pause-1", status = TimerStatus.PAUSED, endTimeEpochMs = null),
            restartedAtEpochMs = baseTime + 2_000L,
            originDevice = DeviceOrigin.WEAR,
        )
        assertEquals(TimerStatus.CANCELLED, pausedResult.terminatedPrevious.status)
        assertEquals("fresh-2", pausedResult.restartedTimer.timerId)
    }

    @Test
    fun createRestartTransition_fromAlreadyTerminalPreservesTerminalStatus() {
        val resolver = TimerConflictResolver(uuidProvider = { "fresh-after-dismiss" })
        val dismissed = timer(
            timerId = "done-1",
            status = TimerStatus.DISMISSED,
            remainingMs = 0L,
            endTimeEpochMs = null,
        )
        val result = resolver.createRestartTransition(
            previousTimer = dismissed,
            restartedAtEpochMs = baseTime + 5_000L,
            originDevice = DeviceOrigin.PHONE,
        )
        assertEquals(TimerStatus.DISMISSED, result.terminatedPrevious.status)
        assertEquals("fresh-after-dismiss", result.restartedTimer.timerId)
    }

    @Test(expected = IllegalArgumentException::class)
    fun createRestartTransition_nonPositiveDurationThrows() {
        val resolver = TimerConflictResolver()
        resolver.createRestartTransition(
            previousTimer = timer(originalDurationMs = 0L),
            restartedAtEpochMs = baseTime,
            originDevice = DeviceOrigin.PHONE,
        )
    }

    @Test
    fun tombstoneCutoff_enforcesStrict48HourBoundary() {
        val resolver = TimerConflictResolver()
        val fortyEightHoursMs = 48L * 60L * 60L * 1000L
        assertEquals(fortyEightHoursMs, TimerConflictResolver.TOMBSTONE_RETENTION_MS)

        val now = baseTime + fortyEightHoursMs
        assertEquals(baseTime, resolver.tombstoneCutoffEpochMs(now))

        val exactBoundaryDismissed = timer(
            timerId = "exact-boundary",
            status = TimerStatus.DISMISSED,
            remainingMs = 0L,
            endTimeEpochMs = null,
            updatedAtEpochMs = baseTime,
        )
        val expiredCancelled = timer(
            timerId = "expired-cancelled",
            status = TimerStatus.CANCELLED,
            remainingMs = 0L,
            endTimeEpochMs = null,
            updatedAtEpochMs = baseTime - 1L,
        )
        val oldRunning = timer(
            timerId = "old-running",
            status = TimerStatus.RUNNING,
            updatedAtEpochMs = baseTime - 10_000L,
        )
        val oldPaused = timer(
            timerId = "old-paused",
            status = TimerStatus.PAUSED,
            endTimeEpochMs = null,
            updatedAtEpochMs = baseTime - 10_000L,
        )
        val oldRinging = timer(
            timerId = "old-ringing",
            status = TimerStatus.RINGING,
            remainingMs = 0L,
            updatedAtEpochMs = baseTime - 10_000L,
        )

        assertFalse(resolver.isExpiredTombstone(exactBoundaryDismissed, now))
        assertTrue(resolver.isExpiredTombstone(expiredCancelled, now))
        assertFalse(resolver.isExpiredTombstone(oldRunning, now))
        assertFalse(resolver.isExpiredTombstone(oldPaused, now))
        assertFalse(resolver.isExpiredTombstone(oldRinging, now))

        val expired = resolver.filterExpiredTombstones(
            listOf(exactBoundaryDismissed, expiredCancelled, oldRunning, oldPaused, oldRinging),
            now,
        )
        assertEquals(listOf(expiredCancelled), expired)
    }
}
