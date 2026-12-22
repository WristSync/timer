package com.dev.wristsynctimer.widget

import com.dev.wristsynctimer.shared.database.ActiveTimerEntity
import com.dev.wristsynctimer.shared.timer.TimerNotificationBridge

/**
 * Keeps active timer notifications and home screen widgets synchronized whenever timer state
 * changes locally, expires, recovers after boot/clock change, or updates via Wear OS sync.
 */
class PhoneTimerNotificationAndWidgetBridge(
    private val notificationBridge: TimerNotificationBridge,
    private val widgetRefresher: PhoneWidgetRefresher,
) : TimerNotificationBridge {
    override fun syncActiveTimerNotifications(activeTimers: List<ActiveTimerEntity>) {
        notificationBridge.syncActiveTimerNotifications(activeTimers)
        widgetRefresher.refreshWidgets()
    }
}
