package com.dev.wristsynctimer.timer

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.dev.wristsynctimer.WristSyncWearApplication
import com.dev.wristsynctimer.shared.timer.TimerIntentContracts
import kotlinx.coroutines.launch

/**
 * Handles notification action buttons (`Pause`, `Resume`, `Restart`, `Dismiss`) on `:wear`.
 */
class TimerActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val timerId = intent.getStringExtra(TimerIntentContracts.EXTRA_TIMER_ID)
        if (timerId.isNullOrBlank()) return

        val container = (context.applicationContext as WristSyncWearApplication).container
        val pendingResult = goAsync()
        container.applicationScope.launch {
            try {
                when (action) {
                    TimerIntentContracts.ACTION_TIMER_PAUSE ->
                        container.timerController.pauseTimer(timerId)
                    TimerIntentContracts.ACTION_TIMER_RESUME ->
                        container.timerController.resumeTimer(timerId)
                    TimerIntentContracts.ACTION_TIMER_RESTART ->
                        container.timerController.restartTimer(timerId)
                    TimerIntentContracts.ACTION_TIMER_DISMISS ->
                        container.timerController.dismissTimer(timerId)
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
