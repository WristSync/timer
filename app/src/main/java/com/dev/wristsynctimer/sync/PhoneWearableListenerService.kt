package com.dev.wristsynctimer.sync

import com.dev.wristsynctimer.WristSyncApplication
import com.dev.wristsynctimer.shared.sync.SyncContracts
import com.google.android.gms.wearable.CapabilityInfo
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.WearableListenerService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Receives fast `/timer/action` messages, `/timer/state` snapshots, and capability reconnect
 * events from the paired Wear OS watch on `:app`.
 */
class PhoneWearableListenerService : WearableListenerService() {

    override fun onMessageReceived(messageEvent: MessageEvent) {
        if (!PhoneSyncEventRouter.shouldHandleMessagePath(messageEvent.path)) return
        val container = (application as WristSyncApplication).container
        val payloadBytes = messageEvent.data.copyOf()
        runBlocking(Dispatchers.IO) {
            withTimeoutOrNull(CALLBACK_TIMEOUT_MS) {
                container.timerSyncEngine.onRemoteActionBytesReceived(payloadBytes)
            }
        }
    }

    override fun onDataChanged(dataEvents: DataEventBuffer) {
        // Extract values synchronously before Play Services closes dataEvents.
        val extracted = mutableListOf<Pair<String?, String>>()
        for (event in dataEvents) {
            if (event.type != DataEvent.TYPE_CHANGED) continue
            val item = event.dataItem
            if (item.uri.path != SyncContracts.PATH_TIMER_STATE) continue
            val json = DataMapItem.fromDataItem(item).dataMap
                .getString(SyncContracts.DataKeys.PAYLOAD_JSON)
            if (!json.isNullOrBlank()) {
                extracted.add(item.uri.host to json)
            }
        }
        if (extracted.isEmpty()) return

        val container = (application as WristSyncApplication).container
        runBlocking(Dispatchers.IO) {
            withTimeoutOrNull(CALLBACK_TIMEOUT_MS) {
                val localNodeId = container.syncTransport.getLocalNodeId()
                for ((sourceNodeId, json) in extracted) {
                    val route = PhoneSyncEventRouter.routeDataEvent(
                        path = SyncContracts.PATH_TIMER_STATE,
                        eventType = DataEvent.TYPE_CHANGED,
                        sourceNodeId = sourceNodeId,
                        localNodeId = localNodeId,
                    )
                    if (route == PhoneDataEventRoute.TIMER_STATE) {
                        container.timerSyncEngine.onRemoteTimerSnapshotJsonReceived(json)
                    }
                }
            }
        }
    }

    override fun onCapabilityChanged(capabilityInfo: CapabilityInfo) {
        if (
            !PhoneSyncEventRouter.shouldReconcileForCapability(
                capabilityName = capabilityInfo.name,
                reachableNodeCount = capabilityInfo.nodes.size,
            )
        ) {
            return
        }
        val container = (application as WristSyncApplication).container
        runBlocking(Dispatchers.IO) {
            withTimeoutOrNull(CALLBACK_TIMEOUT_MS) {
                container.timerSyncEngine.reconcileWithPeer()
                container.presetSyncController.syncAllToPeer()
            }
        }
    }

    private companion object {
        const val CALLBACK_TIMEOUT_MS: Long = 30_000L
    }
}
