package com.dev.wristsynctimer.timer

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.wear.ongoing.OngoingActivity
import androidx.wear.ongoing.Status
import com.dev.wristsynctimer.presentation.MainActivity
import com.dev.wristsynctimer.shared.R as SharedR
import com.dev.wristsynctimer.shared.database.ActiveTimerEntity
import com.dev.wristsynctimer.shared.model.TimerStatus
import com.dev.wristsynctimer.shared.timer.TimerIntentContracts
import com.dev.wristsynctimer.shared.timer.TimerNotificationBridge
import com.dev.wristsynctimer.shared.timer.TimerNotificationContracts
import com.dev.wristsynctimer.shared.timer.TimerTimeFormatter

/**
 * Manages Wear OS (`:wear`) notification channels, version-gated permission checks,
 * active-timer chronometer notifications with Ongoing Activity chip metadata, and full-screen
 * ringing notifications.
 */
class NotificationHelper(
    context: Context,
    private val epochClock: () -> Long = System::currentTimeMillis,
    private val elapsedRealtimeClock: () -> Long = SystemClock::elapsedRealtime,
) : TimerNotificationBridge {
    private val applicationContext: Context = context.applicationContext
    private val notificationManager: NotificationManager = requireNotNull(
        applicationContext.getSystemService(NotificationManager::class.java),
    ) { "NotificationManager system service is unavailable" }
    private val notificationManagerCompat: NotificationManagerCompat =
        NotificationManagerCompat.from(applicationContext)

    fun ensureNotificationChannels() {
        if (notificationManager.getNotificationChannel(
                TimerNotificationContracts.LEGACY_CHANNEL_ID_ACTIVE_TIMERS,
            ) != null
        ) {
            notificationManager.deleteNotificationChannel(
                TimerNotificationContracts.LEGACY_CHANNEL_ID_ACTIVE_TIMERS,
            )
        }

        val activeChannel = NotificationChannel(
            TimerNotificationContracts.CHANNEL_ID_ACTIVE_TIMERS,
            applicationContext.getString(SharedR.string.notification_channel_active_timers_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = applicationContext.getString(
                SharedR.string.notification_channel_active_timers_description,
            )
            setSound(null, null)
            enableVibration(false)
            setShowBadge(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }

        if (notificationManager.getNotificationChannel(
                TimerNotificationContracts.LEGACY_CHANNEL_ID_RINGING_TIMERS,
            ) != null
        ) {
            notificationManager.deleteNotificationChannel(
                TimerNotificationContracts.LEGACY_CHANNEL_ID_RINGING_TIMERS,
            )
        }

        val ringingChannel = NotificationChannel(
            TimerNotificationContracts.CHANNEL_ID_RINGING_TIMERS,
            applicationContext.getString(SharedR.string.notification_channel_ringing_timers_name),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = applicationContext.getString(
                SharedR.string.notification_channel_ringing_timers_description,
            )
            // RingingService owns looping USAGE_ALARM audio & alarm vibration; null sound with a
            // minimal 1ms vibration pattern keeps the channel heads-up-eligible on unlocked
            // screens without double-playing audio.
            setSound(null, null)
            enableVibration(true)
            vibrationPattern = RINGING_CHANNEL_VIBRATION_PATTERN.copyOf()
            setBypassDnd(true)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }

        notificationManager.createNotificationChannels(listOf(activeChannel, ringingChannel))
    }

    fun hasPostNotificationsPermission(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                applicationContext,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }

    fun requiresPostNotificationsPermissionRequest(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasPostNotificationsPermission()

    fun canUseFullScreenIntent(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            notificationManager.canUseFullScreenIntent()
        } else {
            true
        }

    fun createFullScreenIntentSettingsIntent(): Intent? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            Intent(
                Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,
                Uri.fromParts("package", applicationContext.packageName, null),
            )
        } else {
            null
        }

    fun createAppNotificationSettingsIntent(): Intent =
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, applicationContext.packageName)
        }

    fun createAppDetailsSettingsIntent(): Intent =
        Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", applicationContext.packageName, null),
        )

    fun buildActiveTimerNotification(
        timer: ActiveTimerEntity,
        ongoingSpec: OngoingActivitySpec? = null,
    ): Notification {
        ensureNotificationChannels()
        val displayLabel = timer.label.ifBlank {
            applicationContext.getString(SharedR.string.timer_default_label)
        }
        val contentIntent = createOpenAppPendingIntent(
            timerId = timer.timerId,
            openRinging = false,
        )
        val restartIntent = createActionPendingIntent(
            action = TimerIntentContracts.ACTION_TIMER_RESTART,
            timerId = timer.timerId,
        )
        val dismissIntent = createActionPendingIntent(
            action = TimerIntentContracts.ACTION_TIMER_DISMISS,
            timerId = timer.timerId,
        )
        val attachOngoing = ongoingSpec != null && ongoingSpec.primaryTimer.timerId == timer.timerId

        val builder = NotificationCompat.Builder(
            applicationContext,
            TimerNotificationContracts.CHANNEL_ID_ACTIVE_TIMERS,
        )
            .setSmallIcon(SharedR.drawable.ic_notification_timer)
            .setContentTitle(displayLabel)
            .setContentIntent(contentIntent)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setCategory(NotificationCompat.CATEGORY_STOPWATCH)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setGroup(TimerNotificationContracts.GROUP_KEY_ACTIVE_TIMERS)

        val endTime = timer.endTimeEpochMs
        if (timer.status == TimerStatus.RUNNING && endTime != null) {
            val pauseIntent = createActionPendingIntent(
                action = TimerIntentContracts.ACTION_TIMER_PAUSE,
                timerId = timer.timerId,
            )
            builder
                .setWhen(endTime)
                .setShowWhen(true)
                .setUsesChronometer(true)
                .setChronometerCountDown(true)
                .setOngoing(true)
                .addAction(
                    0,
                    applicationContext.getString(SharedR.string.timer_action_pause),
                    pauseIntent,
                )
        } else {
            val resumeIntent = createActionPendingIntent(
                action = TimerIntentContracts.ACTION_TIMER_RESUME,
                timerId = timer.timerId,
            )
            val formattedRemaining = TimerTimeFormatter.formatDuration(timer.remainingMs)
            builder
                .setShowWhen(false)
                .setUsesChronometer(false)
                .setOngoing(attachOngoing)
                .setContentText(
                    applicationContext.getString(
                        SharedR.string.timer_status_paused_format,
                        formattedRemaining,
                    ),
                )
                .addAction(
                    0,
                    applicationContext.getString(SharedR.string.timer_action_resume),
                    resumeIntent,
                )
            if (!attachOngoing) {
                builder.setDeleteIntent(dismissIntent)
            }
        }

        builder
            .addAction(
                0,
                applicationContext.getString(SharedR.string.timer_action_restart),
                restartIntent,
            )
            .addAction(
                0,
                applicationContext.getString(SharedR.string.timer_action_dismiss),
                dismissIntent,
            )

        if (attachOngoing) {
            val status = Status.forPart(
                Status.TimerPart(
                    ongoingSpec.timeZeroElapsedMs,
                    ongoingSpec.pausedAtElapsedMs,
                    ongoingSpec.totalDurationMs,
                ),
            )
            val ongoingActivity = OngoingActivity.Builder(
                applicationContext,
                TimerNotificationContracts.activeNotificationTag(timer.timerId),
                TimerNotificationContracts.NOTIFICATION_ID_ACTIVE_TIMER,
                builder,
            )
                .setStaticIcon(SharedR.drawable.ic_notification_timer)
                .setTouchIntent(contentIntent)
                .setCategory(NotificationCompat.CATEGORY_STOPWATCH)
                .setTitle(displayLabel)
                .setStatus(status)
                .setOngoingActivityId(ONGOING_ACTIVITY_ID)
                .build()
            ongoingActivity.apply(applicationContext)
        }

        return builder.build()
    }

    fun buildRingingNotification(
        timerId: String?,
        label: String,
        totalRingingCount: Int,
    ): Notification {
        ensureNotificationChannels()
        val displayLabel = label.ifBlank {
            applicationContext.getString(SharedR.string.timer_default_label)
        }
        val statusText = if (totalRingingCount > 1) {
            applicationContext.getString(
                SharedR.string.timer_status_ringing_multiple_format,
                totalRingingCount - 1,
            )
        } else {
            applicationContext.getString(SharedR.string.timer_status_ringing)
        }
        val openIntent = createOpenAppPendingIntent(
            timerId = timerId,
            openRinging = true,
        )
        val fullScreenPendingIntent = createRingingFullScreenPendingIntent(timerId = timerId)

        val builder = NotificationCompat.Builder(
            applicationContext,
            TimerNotificationContracts.CHANNEL_ID_RINGING_TIMERS,
        )
            .setSmallIcon(SharedR.drawable.ic_notification_timer)
            .setContentTitle(displayLabel)
            .setContentText(statusText)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(openIntent)
            .setFullScreenIntent(fullScreenPendingIntent, true)

        addRingingActions(
            builder = builder,
            timerId = timerId,
            totalRingingCount = totalRingingCount,
        )

        val ongoingActivity = OngoingActivity.Builder(
            applicationContext,
            TimerNotificationContracts.NOTIFICATION_ID_RINGING,
            builder,
        )
            .setStaticIcon(SharedR.drawable.ic_notification_timer)
            .setTouchIntent(openIntent)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setTitle(displayLabel)
            .setStatus(Status.forPart(Status.TextPart(statusText)))
            .setOngoingActivityId(RINGING_ONGOING_ACTIVITY_ID)
            .build()
        ongoingActivity.apply(applicationContext)

        return builder.build()
    }

    fun buildRingingAlertNotification(
        timerId: String?,
        label: String,
        totalRingingCount: Int,
        onlyAlertOnce: Boolean = false,
    ): Notification {
        ensureNotificationChannels()
        val displayLabel = label.ifBlank {
            applicationContext.getString(SharedR.string.timer_default_label)
        }
        val statusText = if (totalRingingCount > 1) {
            applicationContext.getString(
                SharedR.string.timer_status_ringing_multiple_format,
                totalRingingCount - 1,
            )
        } else {
            applicationContext.getString(SharedR.string.timer_status_ringing)
        }
        val openIntent = createOpenAppPendingIntent(
            timerId = timerId,
            openRinging = true,
        )
        val fullScreenPendingIntent = createRingingFullScreenPendingIntent(timerId = timerId)

        val builder = NotificationCompat.Builder(
            applicationContext,
            TimerNotificationContracts.CHANNEL_ID_RINGING_TIMERS,
        )
            .setSmallIcon(SharedR.drawable.ic_notification_timer)
            .setContentTitle(displayLabel)
            .setContentText(statusText)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(false)
            .setAutoCancel(true)
            .setOnlyAlertOnce(onlyAlertOnce)
            .setContentIntent(openIntent)
            .setFullScreenIntent(fullScreenPendingIntent, true)

        addRingingActions(
            builder = builder,
            timerId = timerId,
            totalRingingCount = totalRingingCount,
        )

        return builder.build()
    }

    private fun addRingingActions(
        builder: NotificationCompat.Builder,
        timerId: String?,
        totalRingingCount: Int,
    ) {
        if (totalRingingCount > 1) {
            builder.addAction(
                0,
                applicationContext.getString(SharedR.string.timer_action_stop_all),
                createDismissAllRingingPendingIntent(),
            )
            if (!timerId.isNullOrBlank()) {
                builder.addAction(
                    0,
                    applicationContext.getString(SharedR.string.timer_action_restart),
                    createActionPendingIntent(
                        action = TimerIntentContracts.ACTION_TIMER_RESTART,
                        timerId = timerId,
                    ),
                )
            }
        } else if (!timerId.isNullOrBlank()) {
            builder
                .addAction(
                    0,
                    applicationContext.getString(SharedR.string.timer_action_dismiss),
                    createActionPendingIntent(
                        action = TimerIntentContracts.ACTION_TIMER_DISMISS,
                        timerId = timerId,
                    ),
                )
                .addAction(
                    0,
                    applicationContext.getString(SharedR.string.timer_action_restart),
                    createActionPendingIntent(
                        action = TimerIntentContracts.ACTION_TIMER_RESTART,
                        timerId = timerId,
                    ),
                )
        } else {
            builder.addAction(
                0,
                applicationContext.getString(SharedR.string.timer_action_dismiss),
                createDismissAllRingingPendingIntent(),
            )
        }
    }

    override fun syncActiveTimerNotifications(activeTimers: List<ActiveTimerEntity>) {
        ensureNotificationChannels()
        val displayableTimers = activeTimers.filter {
            it.status == TimerStatus.RUNNING || it.status == TimerStatus.PAUSED
        }
        val expectedTags = displayableTimers
            .map { TimerNotificationContracts.activeNotificationTag(it.timerId) }
            .toSet()

        for (statusBarNotification in notificationManager.activeNotifications) {
            val tag = statusBarNotification.tag
            if (statusBarNotification.id == TimerNotificationContracts.NOTIFICATION_ID_ACTIVE_TIMER &&
                tag != null &&
                tag !in expectedTags
            ) {
                notificationManager.cancel(tag, TimerNotificationContracts.NOTIFICATION_ID_ACTIVE_TIMER)
            }
        }

        if (!hasPostNotificationsPermission()) return

        val hasRingingTimers = activeTimers.any { it.status == TimerStatus.RINGING }
        val ongoingSpec = if (hasRingingTimers) {
            null
        } else {
            WearOngoingActivityPlanner.plan(
                activeTimers = displayableTimers,
                nowEpochMs = epochClock(),
                nowElapsedRealtimeMs = elapsedRealtimeClock(),
            )
        }

        for (timer in displayableTimers) {
            val tag = TimerNotificationContracts.activeNotificationTag(timer.timerId)
            val timerOngoingSpec = ongoingSpec?.takeIf { it.primaryTimer.timerId == timer.timerId }
            postNotificationSafely(
                tag = tag,
                id = TimerNotificationContracts.NOTIFICATION_ID_ACTIVE_TIMER,
                notification = buildActiveTimerNotification(
                    timer = timer,
                    ongoingSpec = timerOngoingSpec,
                ),
            )
        }
    }

    fun notifyRinging(timer: ActiveTimerEntity, totalRingingCount: Int) {
        if (!hasPostNotificationsPermission()) return
        val notification = buildRingingNotification(
            timerId = timer.timerId,
            label = timer.label,
            totalRingingCount = totalRingingCount,
        )
        postNotificationSafely(
            tag = null,
            id = TimerNotificationContracts.NOTIFICATION_ID_RINGING,
            notification = notification,
        )
    }

    fun notifyRingingAlert(
        timer: ActiveTimerEntity,
        totalRingingCount: Int,
        onlyAlertOnce: Boolean = false,
    ) {
        notifyRingingAlert(
            timerId = timer.timerId,
            label = timer.label,
            totalRingingCount = totalRingingCount,
            onlyAlertOnce = onlyAlertOnce,
        )
    }

    fun notifyRingingAlert(
        timerId: String?,
        label: String,
        totalRingingCount: Int,
        onlyAlertOnce: Boolean = false,
    ) {
        if (!hasPostNotificationsPermission()) return
        val notification = buildRingingAlertNotification(
            timerId = timerId,
            label = label,
            totalRingingCount = totalRingingCount,
            onlyAlertOnce = onlyAlertOnce,
        )
        postNotificationSafely(
            tag = null,
            id = NOTIFICATION_ID_RINGING_ALERT,
            notification = notification,
        )
    }

    fun cancelRingingAlertNotification() {
        notificationManager.cancel(NOTIFICATION_ID_RINGING_ALERT)
    }

    fun notifyRingingFallback(timer: ActiveTimerEntity, totalRingingCount: Int) {
        notifyRinging(timer, totalRingingCount)
        notifyRingingAlert(timer, totalRingingCount)
    }

    fun notifyRingingFallback(
        timerId: String?,
        label: String,
        totalRingingCount: Int,
        onlyAlertOnce: Boolean = false,
    ) {
        if (!hasPostNotificationsPermission()) return
        val notification = buildRingingNotification(
            timerId = timerId,
            label = label,
            totalRingingCount = totalRingingCount,
        )
        postNotificationSafely(
            tag = null,
            id = TimerNotificationContracts.NOTIFICATION_ID_RINGING,
            notification = notification,
        )
        notifyRingingAlert(
            timerId = timerId,
            label = label,
            totalRingingCount = totalRingingCount,
            onlyAlertOnce = onlyAlertOnce,
        )
    }

    fun cancelRingingNotification() {
        notificationManager.cancel(TimerNotificationContracts.NOTIFICATION_ID_RINGING)
        notificationManager.cancel(NOTIFICATION_ID_RINGING_ALERT)
    }

    private fun postNotificationSafely(tag: String?, id: Int, notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                applicationContext,
                Manifest.permission.POST_NOTIFICATIONS,
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        try {
            notificationManagerCompat.notify(tag, id, notification)
        } catch (_: SecurityException) {
            // Permission may have been revoked between check and notify.
        }
    }

    private fun createOpenAppPendingIntent(timerId: String?, openRinging: Boolean): PendingIntent {
        val intent = Intent(applicationContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                Intent.FLAG_ACTIVITY_CLEAR_TOP
            if (!timerId.isNullOrBlank()) {
                data = TimerIntentContracts.timerActionDataUri(
                    action = if (openRinging) "open_ringing" else "open_timer",
                    timerId = timerId,
                )
                putExtra(TimerIntentContracts.EXTRA_TIMER_ID, timerId)
            }
            if (openRinging) {
                putExtra(TimerIntentContracts.EXTRA_OPEN_RINGING, true)
            }
        }
        return PendingIntent.getActivity(
            applicationContext,
            REQUEST_CODE_OPEN_APP,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun createRingingFullScreenPendingIntent(timerId: String?): PendingIntent {
        val intent = Intent(applicationContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_NO_USER_ACTION
            if (!timerId.isNullOrBlank()) {
                data = TimerIntentContracts.timerActionDataUri(
                    action = "full_screen_ringing",
                    timerId = timerId,
                )
                putExtra(TimerIntentContracts.EXTRA_TIMER_ID, timerId)
            }
            putExtra(TimerIntentContracts.EXTRA_OPEN_RINGING, true)
        }
        return PendingIntent.getActivity(
            applicationContext,
            REQUEST_CODE_FULL_SCREEN_RINGING,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun createActionPendingIntent(action: String, timerId: String): PendingIntent {
        val intent = Intent(applicationContext, TimerActionReceiver::class.java).apply {
            this.action = action
            data = TimerIntentContracts.timerActionDataUri(action, timerId)
            putExtra(TimerIntentContracts.EXTRA_TIMER_ID, timerId)
        }
        return PendingIntent.getBroadcast(
            applicationContext,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun createDismissAllRingingPendingIntent(): PendingIntent {
        val intent = Intent(applicationContext, TimerActionReceiver::class.java).apply {
            action = TimerIntentContracts.ACTION_DISMISS_ALL_RINGING
            data = TimerIntentContracts.timerActionDataUri(
                TimerIntentContracts.ACTION_DISMISS_ALL_RINGING,
                "all",
            )
        }
        return PendingIntent.getBroadcast(
            applicationContext,
            REQUEST_CODE_DISMISS_ALL_RINGING,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    companion object {
        const val ONGOING_ACTIVITY_ID: Int = 1001
        const val RINGING_ONGOING_ACTIVITY_ID: Int = 1002
        const val NOTIFICATION_ID_RINGING_ALERT: Int = 1002
        private const val REQUEST_CODE_OPEN_APP = 0
        private const val REQUEST_CODE_FULL_SCREEN_RINGING = 1
        private const val REQUEST_CODE_DISMISS_ALL_RINGING = 2
        internal val RINGING_CHANNEL_VIBRATION_PATTERN: LongArray = longArrayOf(0L, 1L)
    }
}
