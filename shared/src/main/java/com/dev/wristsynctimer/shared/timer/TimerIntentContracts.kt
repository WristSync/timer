package com.dev.wristsynctimer.shared.timer

import android.net.Uri

/**
 * Shared Intent actions, extras, and unique data URI builders used by alarms, notifications,
 * broadcast receivers, and `RingingService` in both `:app` and `:wear`.
 */
object TimerIntentContracts {
    const val ACTION_TIMER_EXPIRED = "com.dev.wristsynctimer.action.TIMER_EXPIRED"
    const val ACTION_TIMER_PAUSE = "com.dev.wristsynctimer.action.TIMER_PAUSE"
    const val ACTION_TIMER_RESUME = "com.dev.wristsynctimer.action.TIMER_RESUME"
    const val ACTION_TIMER_RESTART = "com.dev.wristsynctimer.action.TIMER_RESTART"
    const val ACTION_TIMER_DISMISS = "com.dev.wristsynctimer.action.TIMER_DISMISS"
    const val ACTION_DISMISS_ALL_RINGING = "com.dev.wristsynctimer.action.DISMISS_ALL_RINGING"

    const val ACTION_RINGING_START = "com.dev.wristsynctimer.action.RINGING_START"
    const val ACTION_RINGING_UPDATE = "com.dev.wristsynctimer.action.RINGING_UPDATE"
    const val ACTION_RINGING_STOP = "com.dev.wristsynctimer.action.RINGING_STOP"

    const val EXTRA_TIMER_ID = "com.dev.wristsynctimer.extra.TIMER_ID"
    const val EXTRA_TIMER_LABEL = "com.dev.wristsynctimer.extra.TIMER_LABEL"
    const val EXTRA_SOUND_ID = "com.dev.wristsynctimer.extra.SOUND_ID"
    const val EXTRA_RINGING_COUNT = "com.dev.wristsynctimer.extra.RINGING_COUNT"
    const val EXTRA_OPEN_RINGING = "com.dev.wristsynctimer.extra.OPEN_RINGING"

    fun timerDataUri(timerId: String): Uri = Uri.Builder()
        .scheme("wristsync")
        .authority("timer")
        .appendPath(timerId)
        .build()

    fun timerActionDataUri(action: String, timerId: String): Uri = Uri.Builder()
        .scheme("wristsync")
        .authority("timer-action")
        .appendPath(action)
        .appendPath(timerId)
        .build()
}
