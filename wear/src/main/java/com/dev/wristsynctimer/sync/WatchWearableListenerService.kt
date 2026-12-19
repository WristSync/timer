package com.dev.wristsynctimer.sync

import com.dev.wristsynctimer.WristSyncWearApplication
import com.dev.wristsynctimer.shared.sync.IncomingSoundAsset
import com.dev.wristsynctimer.shared.sync.SyncContracts
import com.google.android.gms.wearable.CapabilityInfo
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.WearableListenerService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Receives fast `/timer/action` messages, `/timer/state` snapshots, `/presets/snapshot` metadata,
 * `/sound/asset/<soundId>` `.mp3` assets, and capability reconnect events on `:wear`.
 */
class WatchWearableListenerService : WearableListenerService() {

    override fun onMessageReceived(messageEvent: MessageEvent) {
        if (!WatchSyncEventRouter.shouldHandleMessagePath(messageEvent.path)) return
        val container = (application as WristSyncWearApplication).container
        val payloadBytes = messageEvent.data.copyOf()
        runBlocking(Dispatchers.IO) {
            withTimeoutOrNull(CALLBACK_TIMEOUT_MS) {
                container.timerSyncEngine.onRemoteActionBytesReceived(payloadBytes)
            }
        }
    }

    override fun onDataChanged(dataEvents: DataEventBuffer) {
        val container = (application as WristSyncWearApplication).container

        // Extract all payloads and Asset references synchronously before dataEvents closes.
        val timerSnapshots = mutableListOf<Pair<String?, String>>()
        val presetSnapshots = mutableListOf<Pair<String?, String>>()
        val changedSoundAssets = mutableListOf<IncomingSoundAsset>()
        val deletedSoundAssets = mutableListOf<Pair<String?, String>>()

        for (event in dataEvents) {
            val item = event.dataItem
            val sourceNodeId = item.uri.host
            val route = WatchSyncEventRouter.routeDataEvent(
                path = item.uri.path,
                eventType = event.type,
                sourceNodeId = sourceNodeId,
                localNodeId = null,
            )
            when (route) {
                WatchDataEventRoute.TimerState -> {
                    val json = DataMapItem.fromDataItem(item).dataMap
                        .getString(SyncContracts.DataKeys.PAYLOAD_JSON)
                    if (!json.isNullOrBlank()) {
                        timerSnapshots.add(sourceNodeId to json)
                    }
                }
                WatchDataEventRoute.PresetsSnapshot -> {
                    val json = DataMapItem.fromDataItem(item).dataMap
                        .getString(SyncContracts.DataKeys.PAYLOAD_JSON)
                    if (!json.isNullOrBlank()) {
                        presetSnapshots.add(sourceNodeId to json)
                    }
                }
                is WatchDataEventRoute.SoundAssetChanged -> {
                    container.wearableSyncTransport.extractIncomingSoundAsset(item)
                        ?.let(changedSoundAssets::add)
                }
                is WatchDataEventRoute.SoundAssetDeleted -> {
                    deletedSoundAssets.add(sourceNodeId to route.soundId)
                }
                WatchDataEventRoute.Ignore -> Unit
            }
        }

        if (
            timerSnapshots.isEmpty() &&
            presetSnapshots.isEmpty() &&
            changedSoundAssets.isEmpty() &&
            deletedSoundAssets.isEmpty()
        ) {
            return
        }

        runBlocking(Dispatchers.IO) {
            withTimeoutOrNull(CALLBACK_TIMEOUT_MS) {
                val localNodeId = container.syncTransport.getLocalNodeId()

                for ((sourceNodeId, json) in timerSnapshots) {
                    if (isFromLocalNode(sourceNodeId, localNodeId)) continue
                    container.timerSyncEngine.onRemoteTimerSnapshotJsonReceived(json)
                }
                for ((sourceNodeId, json) in presetSnapshots) {
                    if (isFromLocalNode(sourceNodeId, localNodeId)) continue
                    container.presetSyncReceiver.onPresetSnapshotJsonReceived(json)
                }
                for (incoming in changedSoundAssets) {
                    if (isFromLocalNode(incoming.metadata.sourceNodeId, localNodeId)) continue
                    container.presetSyncReceiver.onSoundAssetChanged(incoming)
                }
                for ((sourceNodeId, soundId) in deletedSoundAssets) {
                    if (isFromLocalNode(sourceNodeId, localNodeId)) continue
                    container.presetSyncReceiver.onSoundAssetDeleted(soundId)
                }
            }
        }
    }

    override fun onCapabilityChanged(capabilityInfo: CapabilityInfo) {
        if (
            !WatchSyncEventRouter.shouldReconcileForCapability(
                capabilityName = capabilityInfo.name,
                reachableNodeCount = capabilityInfo.nodes.size,
            )
        ) {
            return
        }
        val container = (application as WristSyncWearApplication).container
        runBlocking(Dispatchers.IO) {
            withTimeoutOrNull(CALLBACK_TIMEOUT_MS) {
                container.timerSyncEngine.reconcileWithPeer()
                container.presetSyncReceiver.reconcilePresetsAndSoundsFromPeer()
            }
        }
    }

    private fun isFromLocalNode(sourceNodeId: String?, localNodeId: String?): Boolean =
        sourceNodeId != null && localNodeId != null && sourceNodeId == localNodeId

    private companion object {
        const val CALLBACK_TIMEOUT_MS: Long = 30_000L
    }
}
