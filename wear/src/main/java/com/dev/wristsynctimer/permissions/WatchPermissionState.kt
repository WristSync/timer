package com.dev.wristsynctimer.permissions

import com.dev.wristsynctimer.timer.NotificationHelper

data class WatchPermissionStatus(
    val needsPostNotifications: Boolean = false,
)

interface WatchPermissionChecker {
    fun check(): WatchPermissionStatus
}

class DefaultWatchPermissionChecker(
    private val notificationHelper: NotificationHelper,
) : WatchPermissionChecker {
    override fun check(): WatchPermissionStatus = WatchPermissionStatus(
        needsPostNotifications = notificationHelper.requiresPostNotificationsPermissionRequest(),
    )
}
