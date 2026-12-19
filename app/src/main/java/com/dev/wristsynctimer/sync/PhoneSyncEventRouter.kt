package com.dev.wristsynctimer.sync

import com.dev.wristsynctimer.shared.sync.SyncContracts
import com.google.android.gms.wearable.DataEvent

enum class PhoneDataEventRoute {
    TIMER_STATE,
    IGNORE,
}

/**
 * Pure routing policy for Wear OS Data Layer callbacks received by `:app` (Phone).
 *
 * Phone is the single source of truth for presets and custom sounds, so it ignores remote
 * `/presets/snapshot` and `/sound/asset/` events as well as any event originating from its own
 * node ID.
 */
object PhoneSyncEventRouter {
    fun shouldHandleMessagePath(path: String): Boolean =
        path == SyncContracts.PATH_TIMER_ACTION

    fun routeDataEvent(
        path: String?,
        eventType: Int,
        sourceNodeId: String?,
        localNodeId: String?,
    ): PhoneDataEventRoute {
        if (sourceNodeId != null && localNodeId != null && sourceNodeId == localNodeId) {
            return PhoneDataEventRoute.IGNORE
        }
        return if (eventType == DataEvent.TYPE_CHANGED && path == SyncContracts.PATH_TIMER_STATE) {
            PhoneDataEventRoute.TIMER_STATE
        } else {
            PhoneDataEventRoute.IGNORE
        }
    }

    fun shouldReconcileForCapability(capabilityName: String, reachableNodeCount: Int): Boolean =
        capabilityName == SyncContracts.CAPABILITY_NODE && reachableNodeCount > 0
}
