package com.dev.wristsynctimer.shared.timer

/**
 * Shared notification channel IDs, IDs, group keys, and tags for `:app` and `:wear`.
 */
object TimerNotificationContracts {
    const val LEGACY_CHANNEL_ID_ACTIVE_TIMERS = "wristsync_active_timers"
    const val CHANNEL_ID_ACTIVE_TIMERS = "wristsync_active_timers_v2"
    const val LEGACY_CHANNEL_ID_RINGING_TIMERS = "wristsync_ringing_timers"
    const val CHANNEL_ID_RINGING_TIMERS = "wristsync_ringing_timers_v2"

    const val NOTIFICATION_ID_RINGING = 1001
    const val NOTIFICATION_ID_ACTIVE_TIMER = 2001

    const val GROUP_KEY_ACTIVE_TIMERS = "com.dev.wristsynctimer.group.ACTIVE_TIMERS"

    fun activeNotificationTag(timerId: String): String = "timer_$timerId"
}
