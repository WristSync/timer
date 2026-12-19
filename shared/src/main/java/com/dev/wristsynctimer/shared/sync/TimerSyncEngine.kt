package com.dev.wristsynctimer.shared.sync

import com.dev.wristsynctimer.shared.timer.LocalTimerController
import com.dev.wristsynctimer.shared.timer.RemoteActionApplyResult
import com.dev.wristsynctimer.shared.timer.SnapshotReconcileResult
import kotlinx.serialization.SerializationException

/**
 * Coordinates inbound `/timer/action` messages, inbound `/timer/state` snapshots, and
 * reconnect reconciliation while guarding against own-origin echoes and re-broadcast loops.
 */
class TimerSyncEngine(
    private val localTimerController: LocalTimerController,
    private val syncPublisher: TimerSyncPublisher,
    private val transport: SyncTransport,
    private val localDeviceOrigin: String,
) {
    suspend fun onRemoteActionBytesReceived(payloadBytes: ByteArray): RemoteActionApplyResult {
        val payload = try {
            SyncPayloadCodec.decodeAction(payloadBytes)
        } catch (_: SerializationException) {
            return RemoteActionApplyResult.IGNORED
        } catch (_: IllegalArgumentException) {
            return RemoteActionApplyResult.IGNORED
        }
        return onRemoteActionReceived(payload)
    }

    suspend fun onRemoteActionReceived(payload: TimerActionPayload): RemoteActionApplyResult {
        if (payload.originDevice == localDeviceOrigin) {
            return RemoteActionApplyResult.IGNORED
        }
        val result = localTimerController.applyRemoteAction(payload)
        if (result == RemoteActionApplyResult.NEEDS_SNAPSHOT_RECONCILIATION) {
            reconcileWithPeer()
        }
        return result
    }

    suspend fun onRemoteTimerSnapshotJsonReceived(rawJson: String): SnapshotReconcileResult? {
        val snapshot = try {
            SyncPayloadCodec.decodeActiveTimerSnapshot(rawJson)
        } catch (_: SerializationException) {
            return null
        } catch (_: IllegalArgumentException) {
            return null
        }
        return onRemoteTimerSnapshotReceived(snapshot)
    }

    suspend fun onRemoteTimerSnapshotReceived(
        snapshot: ActiveTimerSnapshot,
    ): SnapshotReconcileResult? {
        if (snapshot.sourceDevice == localDeviceOrigin) {
            return null
        }
        val result = localTimerController.reconcileRemoteSnapshot(
            remoteTimers = snapshot.timers.map { it.toEntity() },
        )
        if (result.remoteWasBehind) {
            syncPublisher.publishStateSnapshot(force = false)
        }
        return result
    }

    suspend fun reconcileWithPeer(): SnapshotReconcileResult {
        val remoteItems = transport.getRemoteTimerStateSnapshots()
        val remoteTimers = remoteItems.flatMap { item ->
            val snapshot = try {
                SyncPayloadCodec.decodeActiveTimerSnapshot(item.payloadJson)
            } catch (_: SerializationException) {
                return@flatMap emptyList()
            } catch (_: IllegalArgumentException) {
                return@flatMap emptyList()
            }
            if (snapshot.sourceDevice == localDeviceOrigin) {
                emptyList()
            } else {
                snapshot.timers.map { it.toEntity() }
            }
        }
        val result = localTimerController.reconcileRemoteSnapshot(remoteTimers)
        if (result.remoteWasBehind) {
            syncPublisher.publishStateSnapshot(force = false)
        }
        return result
    }
}
