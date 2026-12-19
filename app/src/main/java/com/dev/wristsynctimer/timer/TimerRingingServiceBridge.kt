package com.dev.wristsynctimer.timer

import android.app.ForegroundServiceStartNotAllowedException
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import com.dev.wristsynctimer.shared.database.ActiveTimerEntity
import com.dev.wristsynctimer.shared.timer.ExactAlarmHelper
import com.dev.wristsynctimer.shared.timer.TimerRingingController

/**
 * Bridges [TimerRingingController] calls to `:app`'s [RingingService].
 *
 * On Android 15+, when exact-alarm permission is held, `RingingService` promotes with
 * `FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED` so `BOOT_COMPLETED` recovery can start ringing
 * immediately. Otherwise (or if foreground-service start is rejected), posts a fallback ringing
 * notification immediately and schedules an exact-alarm handoff past the 20-second
 * `BOOT_COMPLETED` temp allowlist window.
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
        if (RingingForegroundServicePolicy.shouldDeferBootRecoveryHandoff(
                isBootCompleted = isBootCompleted,
                sdkInt = Build.VERSION.SDK_INT,
                canScheduleExactAlarms = exactAlarmHelper.canScheduleExactAlarms(),
            )
        ) {
            scheduleBootHandoffOrNotify(primaryTimer, totalRingingCount)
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
                Log.w(TAG, "startForegroundService denied for timer=${timer.timerId}", e)
                if (allowExactAlarmHandoff) {
                    scheduleBootHandoffOrNotify(timer, totalRingingCount)
                } else {
                    notificationHelper.notifyRingingFallback(timer, totalRingingCount)
                }
            } else {
                throw e
            }
        }
    }

    private fun scheduleBootHandoffOrNotify(
        timer: ActiveTimerEntity,
        totalRingingCount: Int,
    ) {
        notificationHelper.notifyRingingFallback(timer, totalRingingCount)
        exactAlarmHelper.scheduleTimerAlarm(
            timer.timerId,
            clock() + RingingForegroundServicePolicy.BOOT_FGS_HANDOFF_DELAY_MS,
        )
    }

    private companion object {
        const val TAG = "TimerRingingBridge"
    }
}
