package com.dev.wristsynctimer.sync

import com.dev.wristsynctimer.shared.sync.SyncContracts
import com.google.android.gms.wearable.DataEvent

sealed interface WatchDataEventRoute {
    data object TimerState : WatchDataEventRoute
    data object PresetsSnapshot : WatchDataEventRoute
    data class SoundAssetChanged(val soundId: String) : WatchDataEventRoute
    data class SoundAssetDeleted(val soundId: String) : WatchDataEventRoute
    data object Ignore : WatchDataEventRoute
}

/**
 * Pure routing policy for Wear OS Data Layer callbacks received by `:wear` (Watch).
 */
object WatchSyncEventRouter {
    fun shouldHandleMessagePath(path: String): Boolean =
        path == SyncContracts.PATH_TIMER_ACTION

    fun routeDataEvent(
        path: String?,
        eventType: Int,
        sourceNodeId: String?,
        localNodeId: String?,
    ): WatchDataEventRoute {
        if (path == null) return WatchDataEventRoute.Ignore
        if (sourceNodeId != null && localNodeId != null && sourceNodeId == localNodeId) {
            return WatchDataEventRoute.Ignore
        }

        return when {
            eventType == DataEvent.TYPE_CHANGED && path == SyncContracts.PATH_TIMER_STATE ->
                WatchDataEventRoute.TimerState
            eventType == DataEvent.TYPE_CHANGED && path == SyncContracts.PATH_PRESETS_SNAPSHOT ->
                WatchDataEventRoute.PresetsSnapshot
            else -> {
                val soundId = SyncContracts.extractSoundIdFromAssetPath(path)
                    ?: return WatchDataEventRoute.Ignore
                when (eventType) {
                    DataEvent.TYPE_CHANGED -> WatchDataEventRoute.SoundAssetChanged(soundId)
                    DataEvent.TYPE_DELETED -> WatchDataEventRoute.SoundAssetDeleted(soundId)
                    else -> WatchDataEventRoute.Ignore
                }
            }
        }
    }

    fun shouldReconcileForCapability(capabilityName: String, reachableNodeCount: Int): Boolean =
        capabilityName == SyncContracts.CAPABILITY_NODE && reachableNodeCount > 0
}
