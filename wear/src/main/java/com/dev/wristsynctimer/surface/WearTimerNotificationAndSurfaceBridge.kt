package com.dev.wristsynctimer.surface

import com.dev.wristsynctimer.shared.database.ActiveTimerEntity
import com.dev.wristsynctimer.shared.timer.TimerNotificationBridge

/**
 * Keeps active timer notifications (including the Ongoing Activity chip) and the Watch Face
 * Complication synchronized whenever active timer state changes on `:wear`.
 */
class WearTimerNotificationAndSurfaceBridge(
    private val notificationBridge: TimerNotificationBridge,
    private val surfaceRefresher: WearSurfaceRefresher,
) : TimerNotificationBridge {
    override fun syncActiveTimerNotifications(activeTimers: List<ActiveTimerEntity>) {
        notificationBridge.syncActiveTimerNotifications(activeTimers)
        surfaceRefresher.requestComplicationUpdate()
    }
}
