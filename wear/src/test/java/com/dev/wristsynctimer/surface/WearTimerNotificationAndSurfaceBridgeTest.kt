package com.dev.wristsynctimer.surface

import com.dev.wristsynctimer.shared.database.ActiveTimerEntity
import com.dev.wristsynctimer.shared.model.DeviceOrigin
import com.dev.wristsynctimer.shared.model.TimerStatus
import com.dev.wristsynctimer.shared.timer.TimerNotificationBridge
import org.junit.Assert.assertEquals
import org.junit.Test

class WearTimerNotificationAndSurfaceBridgeTest {

    @Test
    fun syncsNotificationsAndRequestsComplicationUpdate() {
        val syncedSnapshots = mutableListOf<List<ActiveTimerEntity>>()
        var tileUpdates = 0
        var complicationUpdates = 0

        val bridge = WearTimerNotificationAndSurfaceBridge(
            notificationBridge = object : TimerNotificationBridge {
                override fun syncActiveTimerNotifications(activeTimers: List<ActiveTimerEntity>) {
                    syncedSnapshots.add(activeTimers)
                }
            },
            surfaceRefresher = object : WearSurfaceRefresher {
                override fun requestTileUpdate() {
                    tileUpdates++
                }

                override fun requestComplicationUpdate() {
                    complicationUpdates++
                }
            },
        )

        val timer = ActiveTimerEntity(
            timerId = "t1",
            label = "Tea",
            originalDurationMs = 180_000L,
            remainingMs = 180_000L,
            endTimeEpochMs = 200_000L,
            status = TimerStatus.RUNNING,
            originDevice = DeviceOrigin.WEAR,
            updatedAtEpochMs = 20_000L,
        )

        bridge.syncActiveTimerNotifications(listOf(timer))
        assertEquals(listOf(listOf(timer)), syncedSnapshots)
        assertEquals(1, complicationUpdates)
        assertEquals(0, tileUpdates)

        bridge.syncActiveTimerNotifications(emptyList())
        assertEquals(listOf(listOf(timer), emptyList()), syncedSnapshots)
        assertEquals(2, complicationUpdates)
        assertEquals(0, tileUpdates)
    }
}
