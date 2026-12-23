package com.dev.wristsynctimer.permissions

import android.content.Intent
import android.content.SharedPreferences
import android.os.Build
import androidx.core.content.edit

enum class NotificationPermissionAction {
    REQUEST_RUNTIME_PERMISSION,
    OPEN_NOTIFICATION_SETTINGS,
}

object NotificationPermissionActionPlanner {
    fun decide(
        sdkInt: Int,
        hasRuntimePermission: Boolean,
        hasRequestedBefore: Boolean,
        shouldShowRationale: Boolean,
    ): NotificationPermissionAction {
        if (sdkInt < Build.VERSION_CODES.TIRAMISU || hasRuntimePermission) {
            return NotificationPermissionAction.OPEN_NOTIFICATION_SETTINGS
        }
        return if (!hasRequestedBefore || shouldShowRationale) {
            NotificationPermissionAction.REQUEST_RUNTIME_PERMISSION
        } else {
            NotificationPermissionAction.OPEN_NOTIFICATION_SETTINGS
        }
    }

    fun launchFirstAvailableIntent(
        intents: List<Intent>,
        startActivity: (Intent) -> Boolean,
    ): Boolean {
        val seenActions = mutableSetOf<String?>()
        for (intent in intents) {
            if (!seenActions.add(intent.action)) continue
            if (startActivity(intent)) return true
        }
        return false
    }
}

interface NotificationPermissionPromptStore {
    fun hasRequestedNotificationPermission(): Boolean
    fun markNotificationPermissionRequested()
}

class SharedPreferencesNotificationPermissionPromptStore(
    private val sharedPreferences: SharedPreferences,
) : NotificationPermissionPromptStore {
    override fun hasRequestedNotificationPermission(): Boolean =
        sharedPreferences.getBoolean(KEY_HAS_REQUESTED_POST_NOTIFICATIONS, false)

    override fun markNotificationPermissionRequested() {
        sharedPreferences.edit {
            putBoolean(KEY_HAS_REQUESTED_POST_NOTIFICATIONS, true)
        }
    }

    companion object {
        const val KEY_HAS_REQUESTED_POST_NOTIFICATIONS = "has_requested_post_notifications"
    }
}
