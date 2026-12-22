package com.dev.wristsynctimer.timer

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.dev.wristsynctimer.MainActivity
import com.dev.wristsynctimer.WristSyncApplication
import com.dev.wristsynctimer.shared.database.ActiveTimerDao
import com.dev.wristsynctimer.shared.database.CustomSoundDao
import com.dev.wristsynctimer.shared.model.TimerStatus
import com.dev.wristsynctimer.shared.timer.LocalTimerController
import com.dev.wristsynctimer.shared.timer.TimerIntentContracts
import com.dev.wristsynctimer.shared.timer.TimerRingingController
import com.dev.wristsynctimer.widget.PhoneWidgetRefresher
import kotlinx.coroutines.launch

/**
 * Handles notification and home screen widget action buttons (`Pause`, `Resume`, `Restart`,
 * `Dismiss`, `Stop all`, `Restart Recent`, and `Open App`) on `:app`.
 */
class TimerActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val timerId = intent.getStringExtra(TimerIntentContracts.EXTRA_TIMER_ID)

        if (action == ACTION_WIDGET_OPEN_APP) {
            val openAppIntent = buildOpenAppIntent(context, timerId)
            runCatching {
                context.startActivity(openAppIntent)
            }
            return
        }

        if (action != TimerIntentContracts.ACTION_DISMISS_ALL_RINGING && timerId.isNullOrBlank()) {
            return
        }

        val container = (context.applicationContext as WristSyncApplication).container
        val pendingResult = goAsync()
        container.applicationScope.launch {
            try {
                executeAction(
                    action = action,
                    timerId = timerId,
                    timerController = container.timerController,
                    activeTimerDao = container.activeTimerDao,
                    customSoundDao = container.customSoundDao,
                    widgetRefresher = container.widgetRefresher,
                    ringingController = container.ringingController,
                    notificationHelper = container.notificationHelper,
                )
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        const val ACTION_TIMER_RESTART_RECENT =
            "com.dev.wristsynctimer.action.TIMER_RESTART_RECENT"
        const val ACTION_WIDGET_OPEN_APP =
            "com.dev.wristsynctimer.action.WIDGET_OPEN_APP"

        private const val DEFAULT_TIMER_LABEL = "Timer"

        internal fun buildOpenAppIntent(context: Context, timerId: String?): Intent =
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP
                if (!timerId.isNullOrBlank()) {
                    putExtra(TimerIntentContracts.EXTRA_TIMER_ID, timerId)
                }
            }

        internal suspend fun executeAction(
            action: String,
            timerId: String?,
            timerController: LocalTimerController,
            activeTimerDao: ActiveTimerDao,
            customSoundDao: CustomSoundDao,
            widgetRefresher: PhoneWidgetRefresher,
            ringingController: TimerRingingController? = null,
            notificationHelper: NotificationHelper? = null,
        ) {
            when (action) {
                TimerIntentContracts.ACTION_TIMER_PAUSE -> {
                    val id = timerId ?: return
                    if (timerController.pauseTimer(id) == null) {
                        widgetRefresher.refreshWidgets()
                    }
                }
                TimerIntentContracts.ACTION_TIMER_RESUME -> {
                    val id = timerId ?: return
                    if (timerController.resumeTimer(id) == null) {
                        widgetRefresher.refreshWidgets()
                    }
                }
                TimerIntentContracts.ACTION_TIMER_RESTART -> {
                    val id = timerId ?: return
                    if (timerController.restartTimer(id) == null) {
                        widgetRefresher.refreshWidgets()
                    }
                    if (!hasRingingTimers(activeTimerDao)) {
                        notificationHelper?.cancelRingingNotification()
                    }
                }
                TimerIntentContracts.ACTION_TIMER_DISMISS -> {
                    val id = timerId ?: return
                    val existing = activeTimerDao.getById(id)
                    val alreadyTerminalOrMissing = existing == null || existing.status.isTerminal
                    if (existing == null || existing.status.isTerminal) {
                        widgetRefresher.refreshWidgets()
                    } else {
                        val terminalStatus = if (existing.status == TimerStatus.RINGING) {
                            TimerStatus.DISMISSED
                        } else {
                            TimerStatus.CANCELLED
                        }
                        if (timerController.dismissTimer(id, terminalStatus) == null) {
                            widgetRefresher.refreshWidgets()
                        }
                    }
                    if (!hasRingingTimers(activeTimerDao)) {
                        if (alreadyTerminalOrMissing || RingingService.isRingingActive) {
                            ringingController?.stopRinging()
                        }
                        notificationHelper?.cancelRingingNotification()
                    }
                }
                TimerIntentContracts.ACTION_DISMISS_ALL_RINGING -> {
                    timerController.dismissAllRingingTimers()
                    if (!hasRingingTimers(activeTimerDao)) {
                        notificationHelper?.cancelRingingNotification()
                    }
                }
                ACTION_TIMER_RESTART_RECENT -> {
                    val id = timerId ?: return
                    val existing = activeTimerDao.getById(id)
                    if (
                        existing != null &&
                        existing.status.isTerminal &&
                        existing.originalDurationMs > 0L
                    ) {
                        val validSoundId = existing.soundId?.takeIf { soundId ->
                            customSoundDao.getById(soundId) != null
                        }
                        val normalizedLabel = existing.label.trim().ifBlank { DEFAULT_TIMER_LABEL }
                        timerController.startTimer(
                            label = normalizedLabel,
                            durationMs = existing.originalDurationMs,
                            presetId = existing.presetId,
                            soundId = validSoundId,
                        )
                    } else {
                        widgetRefresher.refreshWidgets()
                    }
                }
            }
        }

        private suspend fun hasRingingTimers(activeTimerDao: ActiveTimerDao): Boolean =
            activeTimerDao.getActiveTimers().any { it.status == TimerStatus.RINGING }
    }
}
