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
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.dev.wristsynctimer.MainActivity
import com.dev.wristsynctimer.shared.R as SharedR
import com.dev.wristsynctimer.shared.database.ActiveTimerEntity
import com.dev.wristsynctimer.shared.model.TimerStatus
import com.dev.wristsynctimer.shared.timer.TimerIntentContracts
import com.dev.wristsynctimer.shared.timer.TimerNotificationBridge
import com.dev.wristsynctimer.shared.timer.TimerNotificationContracts
import com.dev.wristsynctimer.shared.timer.TimerTimeFormatter

/**
 * Manages phone (`:app`) notification channels, version-gated permission checks,
 * active-timer chronometer notifications, and full-screen ringing notifications.
 */
class NotificationHelper(context: Context) : TimerNotificationBridge {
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
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = applicationContext.getString(
                SharedR.string.notification_channel_active_timers_description,
            )
            // Keep active timers audibly and haptically silent while staying at IMPORTANCE_DEFAULT
            // so SystemUI shows the primary running countdown as a full card on the lock screen.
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

    fun areNotificationsEnabled(): Boolean =
        hasPostNotificationsPermission() && notificationManagerCompat.areNotificationsEnabled()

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

    fun canPostPromotedNotifications(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
            notificationManager.canPostPromotedNotifications()
        } else {
            true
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

    fun createAppNotificationSettingsIntents(): List<Intent> = listOf(
        createAppNotificationSettingsIntent(),
        createAppDetailsSettingsIntent(),
    )

    fun createPromotedNotificationsSettingsIntent(): Intent =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
            Intent(Settings.ACTION_APP_NOTIFICATION_PROMOTION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, applicationContext.packageName)
            }
        } else {
            createAppNotificationSettingsIntent()
        }

    fun buildActiveTimerNotification(
        timer: ActiveTimerEntity,
        promoteAsLiveUpdate: Boolean = false,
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

        val endTime = timer.endTimeEpochMs
        val isRunning = timer.status == TimerStatus.RUNNING && endTime != null
        val isPrimaryRunning = isRunning && promoteAsLiveUpdate

        val builder = NotificationCompat.Builder(
            applicationContext,
            TimerNotificationContracts.CHANNEL_ID_ACTIVE_TIMERS,
        )
            .setSmallIcon(SharedR.drawable.ic_notification_timer)
            .setContentTitle(displayLabel)
            .setContentIntent(contentIntent)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setOnlyAlertOnce(true)
            .setGroup(TimerNotificationContracts.GROUP_KEY_ACTIVE_TIMERS)

        if (!isPrimaryRunning) {
            builder.setSilent(true)
        }

        if (isRunning) {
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
                .setRequestPromotedOngoing(
                    promoteAsLiveUpdate && Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA,
                )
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
                .setOngoing(false)
                .setRequestPromotedOngoing(false)
                .setDeleteIntent(dismissIntent)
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
            .setFullScreenIntent(openIntent, true)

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

        val primaryRunningTimerId = selectPrimaryRunningTimerId(displayableTimers)
        for (timer in displayableTimers) {
            val tag = TimerNotificationContracts.activeNotificationTag(timer.timerId)
            postNotificationSafely(
                tag = tag,
                id = TimerNotificationContracts.NOTIFICATION_ID_ACTIVE_TIMER,
                notification = buildActiveTimerNotification(
                    timer = timer,
                    promoteAsLiveUpdate = timer.timerId == primaryRunningTimerId,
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

    fun notifyRingingFallback(timer: ActiveTimerEntity, totalRingingCount: Int) {
        notifyRinging(timer, totalRingingCount)
    }

    fun notifyRingingFallback(timerId: String?, label: String, totalRingingCount: Int) {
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
    }

    fun cancelRingingNotification() {
        notificationManager.cancel(TimerNotificationContracts.NOTIFICATION_ID_RINGING)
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
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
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
            0,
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
        private const val REQUEST_CODE_DISMISS_ALL_RINGING = 2
        internal val RINGING_CHANNEL_VIBRATION_PATTERN: LongArray = longArrayOf(0L, 1L)

        internal fun selectPrimaryRunningTimerId(
            activeTimers: List<ActiveTimerEntity>,
        ): String? = activeTimers
            .asSequence()
            .filter { it.status == TimerStatus.RUNNING && it.endTimeEpochMs != null }
            .minWithOrNull(
                compareBy<ActiveTimerEntity> { requireNotNull(it.endTimeEpochMs) }
                    .thenBy { it.timerId },
            )
            ?.timerId
    }
}
