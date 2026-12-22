package com.dev.wristsynctimer.permissions

import com.dev.wristsynctimer.shared.timer.ExactAlarmHelper
import com.dev.wristsynctimer.timer.NotificationHelper

data class PhonePermissionStatus(
    val needsPostNotifications: Boolean = false,
    val needsExactAlarmSettings: Boolean = false,
    val needsFullScreenIntentSettings: Boolean = false,
    val needsPromotedNotificationsSettings: Boolean = false,
) {
    val hasMissingPermissions: Boolean
        get() = needsPostNotifications ||
            needsExactAlarmSettings ||
            needsFullScreenIntentSettings ||
            needsPromotedNotificationsSettings
}

interface PhonePermissionChecker {
    fun check(): PhonePermissionStatus
}

class DefaultPhonePermissionChecker(
    private val notificationHelper: NotificationHelper,
    private val exactAlarmHelper: ExactAlarmHelper,
) : PhonePermissionChecker {
    override fun check(): PhonePermissionStatus {
        val needsPostNotifications = notificationHelper.requiresPostNotificationsPermissionRequest()
        return PhonePermissionStatus(
            needsPostNotifications = needsPostNotifications,
            needsExactAlarmSettings = exactAlarmHelper.requiresExactAlarmPermissionSettings(),
            needsFullScreenIntentSettings = !notificationHelper.canUseFullScreenIntent(),
            needsPromotedNotificationsSettings = !needsPostNotifications &&
                !notificationHelper.canPostPromotedNotifications(),
        )
    }
}
