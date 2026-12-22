package com.dev.wristsynctimer.timer

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.dev.wristsynctimer.WristSyncWearApplication
import com.dev.wristsynctimer.shared.database.ActiveTimerDao
import com.dev.wristsynctimer.shared.model.TimerStatus
import com.dev.wristsynctimer.shared.timer.LocalTimerController
import com.dev.wristsynctimer.shared.timer.TimerIntentContracts
import com.dev.wristsynctimer.shared.timer.TimerRingingController
import kotlinx.coroutines.launch

/**
 * Handles notification action buttons (`Pause`, `Resume`, `Restart`, `Dismiss`, `Stop all`)
 * on `:wear`.
 */
class TimerActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val timerId = intent.getStringExtra(TimerIntentContracts.EXTRA_TIMER_ID)
        if (action != TimerIntentContracts.ACTION_DISMISS_ALL_RINGING && timerId.isNullOrBlank()) {
            return
        }

        val container = (context.applicationContext as WristSyncWearApplication).container
        val pendingResult = goAsync()
        container.applicationScope.launch {
            try {
                executeAction(
                    action = action,
                    timerId = timerId,
                    timerController = container.timerController,
                    activeTimerDao = container.activeTimerDao,
                    ringingController = container.ringingController,
                    notificationHelper = container.notificationHelper,
                )
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        internal suspend fun executeAction(
            action: String,
            timerId: String?,
            timerController: LocalTimerController,
            activeTimerDao: ActiveTimerDao,
            ringingController: TimerRingingController,
            notificationHelper: NotificationHelper,
        ) {
            when (action) {
                TimerIntentContracts.ACTION_TIMER_PAUSE -> {
                    val id = timerId ?: return
                    timerController.pauseTimer(id)
                }
                TimerIntentContracts.ACTION_TIMER_RESUME -> {
                    val id = timerId ?: return
                    timerController.resumeTimer(id)
                }
                TimerIntentContracts.ACTION_TIMER_RESTART -> {
                    val id = timerId ?: return
                    timerController.restartTimer(id)
                    if (!hasRingingTimers(activeTimerDao)) {
                        notificationHelper.cancelRingingNotification()
                    }
                }
                TimerIntentContracts.ACTION_TIMER_DISMISS -> {
                    val id = timerId ?: return
                    val existing = activeTimerDao.getById(id)
                    val alreadyTerminalOrMissing = existing == null || existing.status.isTerminal
                    if (existing != null && !existing.status.isTerminal) {
                        val terminalStatus = if (existing.status == TimerStatus.RINGING) {
                            TimerStatus.DISMISSED
                        } else {
                            TimerStatus.CANCELLED
                        }
                        timerController.dismissTimer(id, terminalStatus)
                    }
                    if (!hasRingingTimers(activeTimerDao)) {
                        if (alreadyTerminalOrMissing || RingingService.isRingingActive) {
                            ringingController.stopRinging()
                        }
                        notificationHelper.cancelRingingNotification()
                    }
                }
                TimerIntentContracts.ACTION_DISMISS_ALL_RINGING -> {
                    timerController.dismissAllRingingTimers()
                    if (!hasRingingTimers(activeTimerDao)) {
                        notificationHelper.cancelRingingNotification()
                    }
                }
            }
        }

        private suspend fun hasRingingTimers(activeTimerDao: ActiveTimerDao): Boolean =
            activeTimerDao.getActiveTimers().any { it.status == TimerStatus.RINGING }
    }
}
