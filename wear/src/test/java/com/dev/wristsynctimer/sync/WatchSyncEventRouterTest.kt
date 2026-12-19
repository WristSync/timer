package com.dev.wristsynctimer.sync

import com.dev.wristsynctimer.shared.sync.SyncContracts
import com.google.android.gms.wearable.DataEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchSyncEventRouterTest {

    @Test
    fun messagePathMatchesOnlyTimerAction() {
        assertTrue(WatchSyncEventRouter.shouldHandleMessagePath(SyncContracts.PATH_TIMER_ACTION))
        assertFalse(WatchSyncEventRouter.shouldHandleMessagePath(SyncContracts.PATH_TIMER_STATE))
        assertFalse(WatchSyncEventRouter.shouldHandleMessagePath("/other"))
    }

    @Test
    fun routesTimerStatePresetsAndSoundAssetsAndIgnoresSelfEvents() {
        assertEquals(
            WatchDataEventRoute.TimerState,
            WatchSyncEventRouter.routeDataEvent(
                path = SyncContracts.PATH_TIMER_STATE,
                eventType = DataEvent.TYPE_CHANGED,
                sourceNodeId = "phone-node",
                localNodeId = "watch-node",
            ),
        )
        assertEquals(
            WatchDataEventRoute.PresetsSnapshot,
            WatchSyncEventRouter.routeDataEvent(
                path = SyncContracts.PATH_PRESETS_SNAPSHOT,
                eventType = DataEvent.TYPE_CHANGED,
                sourceNodeId = "phone-node",
                localNodeId = "watch-node",
            ),
        )
        assertEquals(
            WatchDataEventRoute.SoundAssetChanged("sound-1"),
            WatchSyncEventRouter.routeDataEvent(
                path = SyncContracts.soundAssetPath("sound-1"),
                eventType = DataEvent.TYPE_CHANGED,
                sourceNodeId = "phone-node",
                localNodeId = "watch-node",
            ),
        )
        assertEquals(
            WatchDataEventRoute.SoundAssetDeleted("sound-1"),
            WatchSyncEventRouter.routeDataEvent(
                path = SyncContracts.soundAssetPath("sound-1"),
                eventType = DataEvent.TYPE_DELETED,
                sourceNodeId = "phone-node",
                localNodeId = "watch-node",
            ),
        )
        assertEquals(
            WatchDataEventRoute.Ignore,
            WatchSyncEventRouter.routeDataEvent(
                path = SyncContracts.PATH_TIMER_STATE,
                eventType = DataEvent.TYPE_CHANGED,
                sourceNodeId = "watch-node",
                localNodeId = "watch-node",
            ),
        )
        assertEquals(
            WatchDataEventRoute.Ignore,
            WatchSyncEventRouter.routeDataEvent(
                path = "/sound/asset/nested/bad",
                eventType = DataEvent.TYPE_CHANGED,
                sourceNodeId = "phone-node",
                localNodeId = "watch-node",
            ),
        )
    }

    @Test
    fun capabilityTriggerRequiresMatchingCapabilityAndReachablePeer() {
        assertTrue(
            WatchSyncEventRouter.shouldReconcileForCapability(SyncContracts.CAPABILITY_NODE, 1),
        )
        assertFalse(
            WatchSyncEventRouter.shouldReconcileForCapability(SyncContracts.CAPABILITY_NODE, 0),
        )
        assertFalse(
            WatchSyncEventRouter.shouldReconcileForCapability("other_capability", 2),
        )
    }
}
