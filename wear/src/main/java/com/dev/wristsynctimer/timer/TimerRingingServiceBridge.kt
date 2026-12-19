package com.dev.wristsynctimer.timer

import android.app.ForegroundServiceStartNotAllowedException
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.content.ContextCompat
import com.dev.wristsynctimer.shared.database.ActiveTimerEntity
import com.dev.wristsynctimer.shared.timer.ExactAlarmHelper
import com.dev.wristsynctimer.shared.timer.ExactAlarmScheduleResult
import com.dev.wristsynctimer.shared.timer.TimerRingingController

/**
 * Bridges [TimerRingingController] calls to `:wear`'s [RingingService], handling Android 15+
 * `BOOT_COMPLETED` `mediaPlayback` foreground-service launch restrictions via an immediate exact
 * alarm handoff to [TimerExpiredReceiver].
 */
class TimerRingingServiceBridge(
    context: Context,
    private val exactAlarmHelper: ExactAlarmHelper,
    private val notificationHelper: NotificationHelper,
    private val clock: () -> Long = System::currentTimeMillis,
) : TimerRingingController {
    private val applicationContext: Context = context.applicationContext

    override fun startRinging(timer: ActiveTimerEntity, totalRingingCount: Int) {
        startServiceOrFallback(
            intent = RingingService.createStartIntent(
                context = applicationContext,
                timer = timer,
                totalRingingCount = totalRingingCount,
            ),
            timer = timer,
            totalRingingCount = totalRingingCount,
            allowExactAlarmHandoff = false,
        )
    }

    override fun updateRinging(primaryTimer: ActiveTimerEntity, totalRingingCount: Int) {
        startServiceOrFallback(
            intent = RingingService.createUpdateIntent(
                context = applicationContext,
                timer = primaryTimer,
                totalRingingCount = totalRingingCount,
            ),
            timer = primaryTimer,
            totalRingingCount = totalRingingCount,
            allowExactAlarmHandoff = false,
        )
    }

    override fun startRingingAfterRecovery(
        primaryTimer: ActiveTimerEntity,
        totalRingingCount: Int,
        isBootCompleted: Boolean,
    ) {
        // Android 15 (API 35+) forbids launching mediaPlayback FGS directly from BOOT_COMPLETED.
        if (isBootCompleted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            scheduleImmediateHandoffOrNotify(primaryTimer, totalRingingCount)
            return
        }

        startServiceOrFallback(
            intent = RingingService.createStartIntent(
                context = applicationContext,
                timer = primaryTimer,
                totalRingingCount = totalRingingCount,
            ),
            timer = primaryTimer,
            totalRingingCount = totalRingingCount,
            allowExactAlarmHandoff = true,
        )
    }

    override fun stopRinging() {
        applicationContext.stopService(Intent(applicationContext, RingingService::class.java))
        notificationHelper.cancelRingingNotification()
    }

    private fun startServiceOrFallback(
        intent: Intent,
        timer: ActiveTimerEntity,
        totalRingingCount: Int,
        allowExactAlarmHandoff: Boolean,
    ) {
        try {
            ContextCompat.startForegroundService(applicationContext, intent)
        } catch (e: Exception) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                e is ForegroundServiceStartNotAllowedException
            ) {
                if (allowExactAlarmHandoff) {
                    scheduleImmediateHandoffOrNotify(timer, totalRingingCount)
                } else {
                    notificationHelper.notifyRingingFallback(timer, totalRingingCount)
                }
            } else {
                throw e
            }
        }
    }

    private fun scheduleImmediateHandoffOrNotify(
        timer: ActiveTimerEntity,
        totalRingingCount: Int,
    ) {
        val result = exactAlarmHelper.scheduleTimerAlarm(timer.timerId, clock())
        if (result == ExactAlarmScheduleResult.PERMISSION_DENIED) {
            notificationHelper.notifyRingingFallback(timer, totalRingingCount)
        }
    }
}
