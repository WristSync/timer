package com.dev.wristsynctimer.shared.timer

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings

enum class ExactAlarmScheduleResult {
    SCHEDULED_EXACT,
    SCHEDULED_INEXACT_FALLBACK,
    PERMISSION_DENIED,
}

interface TimerAlarmScheduler {
    fun canScheduleExactAlarms(): Boolean
    fun scheduleTimerAlarm(timerId: String, triggerAtEpochMs: Long): ExactAlarmScheduleResult
    fun cancelTimerAlarm(timerId: String)
}

/**
 * Version-gated exact alarm scheduler shared by `:app` and `:wear`:
 * - API 33+ (`TIRAMISU`): `USE_EXACT_ALARM` (still checks `AlarmManager.canScheduleExactAlarms()`
 *   and handles `SecurityException` defensively).
 * - API 31–32 (`S`–`S_V2`): `SCHEDULE_EXACT_ALARM` + `AlarmManager.canScheduleExactAlarms()`.
 * - API 28–30: calls `setExactAndAllowWhileIdle()` directly.
 */
class ExactAlarmHelper(
    context: Context,
    private val receiverClass: Class<out BroadcastReceiver>,
) : TimerAlarmScheduler {
    private val applicationContext: Context = context.applicationContext
    private val alarmManager: AlarmManager = requireNotNull(
        applicationContext.getSystemService(AlarmManager::class.java),
    ) { "AlarmManager system service is unavailable" }

    override fun canScheduleExactAlarms(): Boolean = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU ->
            alarmManager.canScheduleExactAlarms()
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            alarmManager.canScheduleExactAlarms()
        else -> true
    }

    fun requiresExactAlarmPermissionSettings(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !canScheduleExactAlarms()

    fun createRequestExactAlarmPermissionIntent(): Intent? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Intent(
                Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                Uri.fromParts("package", applicationContext.packageName, null),
            )
        } else {
            null
        }

    override fun scheduleTimerAlarm(
        timerId: String,
        triggerAtEpochMs: Long,
    ): ExactAlarmScheduleResult {
        val pendingIntent = PendingIntent.getBroadcast(
            applicationContext,
            0,
            createAlarmIntent(timerId),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        return when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU ->
                tryScheduleExactOrFallback(triggerAtEpochMs, pendingIntent)
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
                if (alarmManager.canScheduleExactAlarms()) {
                    tryScheduleExactOrFallback(triggerAtEpochMs, pendingIntent)
                } else {
                    scheduleInexactFallback(triggerAtEpochMs, pendingIntent)
                }
            }
            else -> {
                alarmManager.setExactAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerAtEpochMs,
                    pendingIntent,
                )
                ExactAlarmScheduleResult.SCHEDULED_EXACT
            }
        }
    }

    override fun cancelTimerAlarm(timerId: String) {
        val existing = PendingIntent.getBroadcast(
            applicationContext,
            0,
            createAlarmIntent(timerId),
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        ) ?: return
        alarmManager.cancel(existing)
        existing.cancel()
    }

    private fun tryScheduleExactOrFallback(
        triggerAtEpochMs: Long,
        pendingIntent: PendingIntent,
    ): ExactAlarmScheduleResult = try {
        alarmManager.setExactAndAllowWhileIdle(
            AlarmManager.RTC_WAKEUP,
            triggerAtEpochMs,
            pendingIntent,
        )
        ExactAlarmScheduleResult.SCHEDULED_EXACT
    } catch (_: SecurityException) {
        scheduleInexactFallback(triggerAtEpochMs, pendingIntent)
    }

    private fun scheduleInexactFallback(
        triggerAtEpochMs: Long,
        pendingIntent: PendingIntent,
    ): ExactAlarmScheduleResult = try {
        alarmManager.setAndAllowWhileIdle(
            AlarmManager.RTC_WAKEUP,
            triggerAtEpochMs,
            pendingIntent,
        )
        ExactAlarmScheduleResult.SCHEDULED_INEXACT_FALLBACK
    } catch (_: SecurityException) {
        ExactAlarmScheduleResult.PERMISSION_DENIED
    }

    private fun createAlarmIntent(timerId: String): Intent =
        Intent(applicationContext, receiverClass).apply {
            action = TimerIntentContracts.ACTION_TIMER_EXPIRED
            data = TimerIntentContracts.timerDataUri(timerId)
            putExtra(TimerIntentContracts.EXTRA_TIMER_ID, timerId)
        }
}
