package com.dev.wristsynctimer.shared.sync

import com.dev.wristsynctimer.shared.database.ActiveTimerDao
import com.dev.wristsynctimer.shared.database.ActiveTimerEntity
import com.dev.wristsynctimer.shared.timer.TimerConflictResolver
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Publishes local timer mutations and authoritative state snapshots over the Wear OS Data Layer.
 */
interface TimerSyncPublisher {
    suspend fun publishLocalAction(action: TimerActionPayload)
    suspend fun publishStateSnapshot(force: Boolean = false)
}

object NoOpTimerSyncPublisher : TimerSyncPublisher {
    override suspend fun publishLocalAction(action: TimerActionPayload) = Unit
    override suspend fun publishStateSnapshot(force: Boolean) = Unit
}

/**
 * Sends low-latency `/timer/action` messages via `MessageClient` and publishes authoritative
 * `.setUrgent()` `/timer/state` snapshots via `DataClient`, skipping unchanged snapshots when
 * [force] is `false`.
 */
class DefaultTimerSyncPublisher(
    private val activeTimerDao: ActiveTimerDao,
    private val transport: SyncTransport,
    private val deviceOrigin: String,
    private val conflictResolver: TimerConflictResolver = TimerConflictResolver(),
    private val clock: () -> Long = System::currentTimeMillis,
    private val dispatchTimeoutMs: Long = DEFAULT_DISPATCH_TIMEOUT_MS,
) : TimerSyncPublisher {

    private val publishMutex = Mutex()
    private var lastPublishedTimers: Map<String, ActiveTimerEntity>? = null

    override suspend fun publishLocalAction(action: TimerActionPayload) {
        try {
            withTimeoutOrNull(dispatchTimeoutMs) {
                transport.sendTimerAction(SyncPayloadCodec.encodeAction(action))
                publishStateSnapshotLocked(force = true)
            }
        } catch (e: CancellationException) {
            throw e
        }
    }

    override suspend fun publishStateSnapshot(force: Boolean) {
        try {
            withTimeoutOrNull(dispatchTimeoutMs) {
                publishStateSnapshotLocked(force = force)
            }
        } catch (e: CancellationException) {
            throw e
        }
    }

    private suspend fun publishStateSnapshotLocked(force: Boolean) {
        publishMutex.withLock {
            val now = clock()
            activeTimerDao.pruneExpiredTombstones(conflictResolver.tombstoneCutoffEpochMs(now))
            val allTimers = activeTimerDao.getAllIncludingTombstones()
            val currentMap = allTimers.associateBy { it.timerId }
            if (!force && lastPublishedTimers == currentMap) return

            val snapshot = ActiveTimerSnapshot(
                schemaVersion = SyncContracts.SNAPSHOT_SCHEMA_VERSION,
                sourceDevice = deviceOrigin,
                generatedAtEpochMs = now,
                timers = allTimers.map { it.toSynced() },
            )
            val encoded = SyncPayloadCodec.encodeActiveTimerSnapshot(snapshot)
            if (transport.putTimerStateSnapshot(encoded, now)) {
                lastPublishedTimers = currentMap
            }
        }
    }

    companion object {
        const val DEFAULT_DISPATCH_TIMEOUT_MS: Long = 5_000L
    }
}
