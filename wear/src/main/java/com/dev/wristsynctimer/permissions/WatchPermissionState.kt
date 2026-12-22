package com.dev.wristsynctimer.permissions

import com.dev.wristsynctimer.timer.NotificationHelper

data class WatchPermissionStatus(
    val needsPostNotifications: Boolean = false,
    val needsFullScreenIntentSettings: Boolean = false,
) {
    val hasMissingPermissions: Boolean
        get() = needsPostNotifications || needsFullScreenIntentSettings
}

interface WatchPermissionChecker {
    fun check(): WatchPermissionStatus
}

class DefaultWatchPermissionChecker(
    private val requiresPostNotifications: () -> Boolean,
    private val canUseFullScreenIntent: () -> Boolean,
) : WatchPermissionChecker {
    constructor(notificationHelper: NotificationHelper) : this(
        requiresPostNotifications = notificationHelper::requiresPostNotificationsPermissionRequest,
        canUseFullScreenIntent = notificationHelper::canUseFullScreenIntent,
    )

    override fun check(): WatchPermissionStatus = WatchPermissionStatus(
        needsPostNotifications = requiresPostNotifications(),
        needsFullScreenIntentSettings = !canUseFullScreenIntent(),
    )
}
