package com.dev.wristsynctimer.sync

import com.dev.wristsynctimer.shared.sync.SyncContracts
import com.google.android.gms.wearable.DataEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneSyncEventRouterTest {

    @Test
    fun messagePathMatchesOnlyTimerAction() {
        assertTrue(PhoneSyncEventRouter.shouldHandleMessagePath(SyncContracts.PATH_TIMER_ACTION))
        assertFalse(PhoneSyncEventRouter.shouldHandleMessagePath(SyncContracts.PATH_TIMER_STATE))
        assertFalse(PhoneSyncEventRouter.shouldHandleMessagePath("/other"))
    }

    @Test
    fun routesRemoteTimerStateOnlyAndIgnoresPhoneAuthoredOrSelfEvents() {
        assertEquals(
            PhoneDataEventRoute.TIMER_STATE,
            PhoneSyncEventRouter.routeDataEvent(
                path = SyncContracts.PATH_TIMER_STATE,
                eventType = DataEvent.TYPE_CHANGED,
                sourceNodeId = "watch-node",
                localNodeId = "phone-node",
            ),
        )
        assertEquals(
            PhoneDataEventRoute.IGNORE,
            PhoneSyncEventRouter.routeDataEvent(
                path = SyncContracts.PATH_TIMER_STATE,
                eventType = DataEvent.TYPE_DELETED,
                sourceNodeId = "watch-node",
                localNodeId = "phone-node",
            ),
        )
        assertEquals(
            PhoneDataEventRoute.IGNORE,
            PhoneSyncEventRouter.routeDataEvent(
                path = SyncContracts.PATH_TIMER_STATE,
                eventType = DataEvent.TYPE_CHANGED,
                sourceNodeId = "phone-node",
                localNodeId = "phone-node",
            ),
        )
        assertEquals(
            PhoneDataEventRoute.IGNORE,
            PhoneSyncEventRouter.routeDataEvent(
                path = SyncContracts.PATH_PRESETS_SNAPSHOT,
                eventType = DataEvent.TYPE_CHANGED,
                sourceNodeId = "watch-node",
                localNodeId = "phone-node",
            ),
        )
        assertEquals(
            PhoneDataEventRoute.IGNORE,
            PhoneSyncEventRouter.routeDataEvent(
                path = SyncContracts.soundAssetPath("s1"),
                eventType = DataEvent.TYPE_CHANGED,
                sourceNodeId = "watch-node",
                localNodeId = "phone-node",
            ),
        )
    }

    @Test
    fun capabilityTriggerRequiresMatchingCapabilityAndReachablePeer() {
        assertTrue(
            PhoneSyncEventRouter.shouldReconcileForCapability(SyncContracts.CAPABILITY_NODE, 1),
        )
        assertFalse(
            PhoneSyncEventRouter.shouldReconcileForCapability(SyncContracts.CAPABILITY_NODE, 0),
        )
        assertFalse(
            PhoneSyncEventRouter.shouldReconcileForCapability("other_capability", 1),
        )
    }
}
