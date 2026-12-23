package com.dev.wristsynctimer.timer

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.net.Uri
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.test.core.app.ApplicationProvider
import com.dev.wristsynctimer.shared.database.ActiveTimerEntity
import com.dev.wristsynctimer.shared.model.DeviceOrigin
import com.dev.wristsynctimer.shared.model.TimerStatus
import com.dev.wristsynctimer.shared.timer.TimerIntentContracts
import com.dev.wristsynctimer.shared.timer.TimerNotificationContracts
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class PhoneNotificationHelperTest {

    private lateinit var app: Application
    private lateinit var notificationManager: NotificationManager
    private lateinit var helper: NotificationHelper

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        notificationManager = app.getSystemService(NotificationManager::class.java)
        helper = NotificationHelper(app)
    }

    @Test
    fun ensureNotificationChannelsDeletesLegacyAndConfiguresActiveAndRingingChannels() {
        notificationManager.createNotificationChannel(
            NotificationChannel(
                TimerNotificationContracts.LEGACY_CHANNEL_ID_ACTIVE_TIMERS,
                "Legacy Active",
                NotificationManager.IMPORTANCE_LOW,
            ),
        )
        notificationManager.createNotificationChannel(
            NotificationChannel(
                TimerNotificationContracts.LEGACY_CHANNEL_ID_RINGING_TIMERS,
                "Legacy",
                NotificationManager.IMPORTANCE_HIGH,
            ),
        )

        helper.ensureNotificationChannels()

        assertNull(
            notificationManager.getNotificationChannel(
                TimerNotificationContracts.LEGACY_CHANNEL_ID_ACTIVE_TIMERS,
            ),
        )
        assertNull(
            notificationManager.getNotificationChannel(
                TimerNotificationContracts.LEGACY_CHANNEL_ID_RINGING_TIMERS,
            ),
        )

        val ringingChannel = notificationManager.getNotificationChannel(
            TimerNotificationContracts.CHANNEL_ID_RINGING_TIMERS,
        )
        assertNotNull(ringingChannel)
        requireNotNull(ringingChannel)
        assertEquals("wristsync_ringing_timers_v2", ringingChannel.id)
        assertEquals(NotificationManager.IMPORTANCE_HIGH, ringingChannel.importance)
        assertNull(ringingChannel.sound)
        assertTrue(ringingChannel.shouldVibrate())
        assertArrayEquals(longArrayOf(0L, 1L), ringingChannel.vibrationPattern)
        assertTrue(ringingChannel.canBypassDnd())
        assertEquals(Notification.VISIBILITY_PUBLIC, ringingChannel.lockscreenVisibility)

        val activeChannel = notificationManager.getNotificationChannel(
            TimerNotificationContracts.CHANNEL_ID_ACTIVE_TIMERS,
        )
        assertNotNull(activeChannel)
        requireNotNull(activeChannel)
        assertEquals("wristsync_active_timers_v2", activeChannel.id)
        assertEquals(NotificationManager.IMPORTANCE_DEFAULT, activeChannel.importance)
        assertNull(activeChannel.sound)
        assertFalse(activeChannel.shouldVibrate())
        assertEquals(Notification.VISIBILITY_PUBLIC, activeChannel.lockscreenVisibility)
    }

    @Test
    fun buildRingingNotificationIsHeadsUpEligibleAndNotSilent() {
        val notification = helper.buildRingingNotification(
            timerId = "timer-1",
            label = "Pasta",
            totalRingingCount = 1,
        )

        assertEquals(TimerNotificationContracts.CHANNEL_ID_RINGING_TIMERS, notification.channelId)
        assertEquals(NotificationCompat.CATEGORY_ALARM, notification.category)
        assertTrue((notification.flags and Notification.FLAG_ONGOING_EVENT) != 0)
        assertNotEquals(NotificationCompat.GROUP_KEY_SILENT, notification.group)
        assertEquals(Notification.GROUP_ALERT_ALL, notification.groupAlertBehavior)

        val fullScreenIntent = notification.fullScreenIntent
        assertNotNull(fullScreenIntent)
        val savedIntent = Shadows.shadowOf(requireNotNull(fullScreenIntent)).savedIntent
        assertEquals("com.dev.wristsynctimer.MainActivity", savedIntent.component?.className)
        assertTrue(savedIntent.getBooleanExtra(TimerIntentContracts.EXTRA_OPEN_RINGING, false))
        assertEquals("timer-1", savedIntent.getStringExtra(TimerIntentContracts.EXTRA_TIMER_ID))

        assertEquals(2, notification.actions.size)
    }

    @Test
    fun buildRingingNotificationWiresFreshDismissForSingleAndStopAllForMultiple() {
        val firstSingle = helper.buildRingingNotification(
            timerId = "timer-1",
            label = "Tea",
            totalRingingCount = 1,
        )
        assertEquals("Dismiss", firstSingle.actions[0].title.toString())
        val firstDismissPi = firstSingle.actions[0].actionIntent
        val firstDismissIntent = Shadows.shadowOf(firstDismissPi).savedIntent
        assertEquals(TimerIntentContracts.ACTION_TIMER_DISMISS, firstDismissIntent.action)
        assertEquals(
            TimerIntentContracts.timerActionDataUri(TimerIntentContracts.ACTION_TIMER_DISMISS, "timer-1"),
            firstDismissIntent.data,
        )
        assertEquals("timer-1", firstDismissIntent.getStringExtra(TimerIntentContracts.EXTRA_TIMER_ID))
        assertEquals("Restart", firstSingle.actions[1].title.toString())

        val secondSingle = helper.buildRingingNotification(
            timerId = "timer-2",
            label = "Pasta",
            totalRingingCount = 1,
        )
        val secondDismissPi = secondSingle.actions[0].actionIntent
        assertNotEquals(firstDismissPi, secondDismissPi)
        val secondDismissIntent = Shadows.shadowOf(secondDismissPi).savedIntent
        assertEquals("timer-2", secondDismissIntent.getStringExtra(TimerIntentContracts.EXTRA_TIMER_ID))

        val multiple = helper.buildRingingNotification(
            timerId = "timer-2",
            label = "Pasta",
            totalRingingCount = 2,
        )
        assertEquals("Stop all", multiple.actions[0].title.toString())
        val stopAllIntent = Shadows.shadowOf(multiple.actions[0].actionIntent).savedIntent
        assertEquals(TimerIntentContracts.ACTION_DISMISS_ALL_RINGING, stopAllIntent.action)
        assertEquals("Restart", multiple.actions[1].title.toString())
        val restartIntent = Shadows.shadowOf(multiple.actions[1].actionIntent).savedIntent
        assertEquals(TimerIntentContracts.ACTION_TIMER_RESTART, restartIntent.action)
        assertEquals("timer-2", restartIntent.getStringExtra(TimerIntentContracts.EXTRA_TIMER_ID))
    }

    @Test
    @Config(sdk = [36], application = Application::class)
    fun liveUpdatesPromotesOnlySoonestRunningTimerOnApi36AndUsesDefaultImportanceChannel() {
        helper.ensureNotificationChannels()
        val activeChannel = notificationManager.getNotificationChannel(
            TimerNotificationContracts.CHANNEL_ID_ACTIVE_TIMERS,
        )
        assertNotNull(activeChannel)
        requireNotNull(activeChannel)
        assertEquals("wristsync_active_timers_v2", activeChannel.id)
        assertEquals(NotificationManager.IMPORTANCE_DEFAULT, activeChannel.importance)
        assertNotEquals(NotificationManager.IMPORTANCE_MIN, activeChannel.importance)
        assertNull(activeChannel.sound)
        assertFalse(activeChannel.shouldVibrate())
        assertEquals(Notification.VISIBILITY_PUBLIC, activeChannel.lockscreenVisibility)

        val now = 1_700_000_000_000L
        val runningSoon = sampleActiveTimer(
            timerId = "timer-soon",
            label = "Tea",
            status = TimerStatus.RUNNING,
            remainingMs = 10_000L,
            endTimeEpochMs = now + 10_000L,
        )
        val runningLater = sampleActiveTimer(
            timerId = "timer-later",
            label = "Laundry",
            status = TimerStatus.RUNNING,
            remainingMs = 60_000L,
            endTimeEpochMs = now + 60_000L,
        )
        val paused = sampleActiveTimer(
            timerId = "timer-paused",
            label = "Stretch",
            status = TimerStatus.PAUSED,
            remainingMs = 30_000L,
            endTimeEpochMs = null,
        )

        helper.syncActiveTimerNotifications(listOf(runningLater, paused, runningSoon))

        val soonNotification = findActiveNotification("timer-soon")
        assertNotNull(soonNotification)
        requireNotNull(soonNotification)
        assertEquals(TimerNotificationContracts.CHANNEL_ID_ACTIVE_TIMERS, soonNotification.channelId)
        assertEquals(NotificationCompat.VISIBILITY_PUBLIC, soonNotification.visibility)
        assertEquals(NotificationCompat.CATEGORY_PROGRESS, soonNotification.category)
        assertTrue((soonNotification.flags and Notification.FLAG_ONGOING_EVENT) != 0)
        assertTrue((soonNotification.flags and Notification.FLAG_ONLY_ALERT_ONCE) != 0)
        assertEquals(0, soonNotification.flags and Notification.FLAG_GROUP_SUMMARY)
        assertNotEquals(NotificationCompat.GROUP_KEY_SILENT, soonNotification.group)
        assertEquals(Notification.GROUP_ALERT_ALL, soonNotification.groupAlertBehavior)
        assertTrue(
            soonNotification.extras.getBoolean(
                NotificationCompat.EXTRA_REQUEST_PROMOTED_ONGOING,
                false,
            ),
        )
        assertTrue(soonNotification.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER, false))
        assertTrue(
            soonNotification.extras.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN, false),
        )
        assertTrue(soonNotification.extras.getBoolean(Notification.EXTRA_SHOW_WHEN, false))
        assertEquals(runningSoon.endTimeEpochMs, soonNotification.`when`)
        assertFalse(soonNotification.extras.getBoolean(Notification.EXTRA_COLORIZED, false))
        @Suppress("DEPRECATION")
        assertNull(soonNotification.contentView)
        @Suppress("DEPRECATION")
        assertNull(soonNotification.bigContentView)

        val laterNotification = findActiveNotification("timer-later")
        assertNotNull(laterNotification)
        requireNotNull(laterNotification)
        assertTrue((laterNotification.flags and Notification.FLAG_ONGOING_EVENT) != 0)
        assertEquals(Notification.GROUP_ALERT_SUMMARY, laterNotification.groupAlertBehavior)
        assertFalse(
            laterNotification.extras.getBoolean(
                NotificationCompat.EXTRA_REQUEST_PROMOTED_ONGOING,
                false,
            ),
        )

        val pausedNotification = findActiveNotification("timer-paused")
        assertNotNull(pausedNotification)
        requireNotNull(pausedNotification)
        assertEquals(0, pausedNotification.flags and Notification.FLAG_ONGOING_EVENT)
        assertEquals(Notification.GROUP_ALERT_SUMMARY, pausedNotification.groupAlertBehavior)
        assertFalse(
            pausedNotification.extras.getBoolean(
                NotificationCompat.EXTRA_REQUEST_PROMOTED_ONGOING,
                false,
            ),
        )
    }

    @Test
    @Config(sdk = [36], application = Application::class)
    fun syncActiveTimerNotificationsDemotesWhenPausedAndCancelsWhenDismissedOnApi36() {
        val timer = sampleActiveTimer(
            timerId = "timer-1",
            label = "Pasta",
            status = TimerStatus.RUNNING,
            remainingMs = 45_000L,
            endTimeEpochMs = 1_700_000_045_000L,
        )

        helper.syncActiveTimerNotifications(listOf(timer))
        val runningNotification = findActiveNotification("timer-1")
        assertNotNull(runningNotification)
        requireNotNull(runningNotification)
        assertTrue(
            runningNotification.extras.getBoolean(
                NotificationCompat.EXTRA_REQUEST_PROMOTED_ONGOING,
                false,
            ),
        )

        helper.syncActiveTimerNotifications(
            listOf(
                timer.copy(
                    status = TimerStatus.PAUSED,
                    remainingMs = 20_000L,
                    endTimeEpochMs = null,
                ),
            ),
        )
        val pausedNotification = findActiveNotification("timer-1")
        assertNotNull(pausedNotification)
        requireNotNull(pausedNotification)
        assertEquals(0, pausedNotification.flags and Notification.FLAG_ONGOING_EVENT)
        assertFalse(
            pausedNotification.extras.getBoolean(
                NotificationCompat.EXTRA_REQUEST_PROMOTED_ONGOING,
                false,
            ),
        )

        helper.syncActiveTimerNotifications(emptyList())
        assertNull(findActiveNotification("timer-1"))
    }

    @Test
    @Config(sdk = [36], application = Application::class)
    fun createPromotedNotificationsSettingsIntentUsesPromotionActionOnApi36() {
        val intent = helper.createPromotedNotificationsSettingsIntent()
        assertEquals(Settings.ACTION_APP_NOTIFICATION_PROMOTION_SETTINGS, intent.action)
        assertEquals(app.packageName, intent.getStringExtra(Settings.EXTRA_APP_PACKAGE))
    }

    @Test
    fun buildActiveTimerNotificationDoesNotRequestPromotionOnApi35() {
        val timer = sampleActiveTimer(
            timerId = "timer-api35",
            label = "Eggs",
            status = TimerStatus.RUNNING,
            remainingMs = 300_000L,
            endTimeEpochMs = 1_700_000_300_000L,
        )

        val notification = helper.buildActiveTimerNotification(
            timer = timer,
            promoteAsLiveUpdate = true,
        )
        assertEquals(TimerNotificationContracts.CHANNEL_ID_ACTIVE_TIMERS, notification.channelId)
        assertEquals(NotificationCompat.VISIBILITY_PUBLIC, notification.visibility)
        assertTrue((notification.flags and Notification.FLAG_ONGOING_EVENT) != 0)
        assertTrue((notification.flags and Notification.FLAG_ONLY_ALERT_ONCE) != 0)
        assertEquals(Notification.GROUP_ALERT_ALL, notification.groupAlertBehavior)
        assertFalse(
            notification.extras.getBoolean(
                NotificationCompat.EXTRA_REQUEST_PROMOTED_ONGOING,
                false,
            ),
        )
        val secondaryNotification = helper.buildActiveTimerNotification(
            timer = timer,
            promoteAsLiveUpdate = false,
        )
        assertEquals(Notification.GROUP_ALERT_SUMMARY, secondaryNotification.groupAlertBehavior)
        assertTrue(helper.canPostPromotedNotifications())
        assertEquals(
            Settings.ACTION_APP_NOTIFICATION_SETTINGS,
            helper.createPromotedNotificationsSettingsIntent().action,
        )
    }

    @Test
    fun createAppNotificationAndDetailsSettingsIntentsTargetThisPackage() {
        val notificationSettingsIntent = helper.createAppNotificationSettingsIntent()
        assertEquals(Settings.ACTION_APP_NOTIFICATION_SETTINGS, notificationSettingsIntent.action)
        assertEquals(
            app.packageName,
            notificationSettingsIntent.getStringExtra(Settings.EXTRA_APP_PACKAGE),
        )

        val detailsSettingsIntent = helper.createAppDetailsSettingsIntent()
        assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, detailsSettingsIntent.action)
        assertEquals(
            Uri.fromParts("package", app.packageName, null),
            detailsSettingsIntent.data,
        )

        val intents = helper.createAppNotificationSettingsIntents()
        assertEquals(
            listOf(
                Settings.ACTION_APP_NOTIFICATION_SETTINGS,
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            ),
            intents.map { it.action },
        )
    }

    @Test
    fun areNotificationsEnabledChecksRuntimePermissionAndOsSettingOnApi35() {
        val shadowNotificationManager = Shadows.shadowOf(notificationManager)
        shadowNotificationManager.setNotificationsEnabled(true)
        assertTrue(helper.areNotificationsEnabled())

        shadowNotificationManager.setNotificationsEnabled(false)
        assertFalse(helper.areNotificationsEnabled())

        shadowNotificationManager.setNotificationsEnabled(true)
        Shadows.shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        assertFalse(helper.areNotificationsEnabled())
    }

    @Test
    @Config(sdk = [32], application = Application::class)
    fun areNotificationsEnabledChecksOsSettingOnApi32() {
        val shadowNotificationManager = Shadows.shadowOf(notificationManager)
        shadowNotificationManager.setNotificationsEnabled(true)
        assertTrue(helper.areNotificationsEnabled())

        shadowNotificationManager.setNotificationsEnabled(false)
        assertFalse(helper.areNotificationsEnabled())
    }

    private fun findActiveNotification(timerId: String): Notification? {
        val expectedTag = TimerNotificationContracts.activeNotificationTag(timerId)
        return notificationManager.activeNotifications.firstOrNull {
            it.id == TimerNotificationContracts.NOTIFICATION_ID_ACTIVE_TIMER &&
                it.tag == expectedTag
        }?.notification
    }

    private fun sampleActiveTimer(
        timerId: String,
        label: String,
        status: TimerStatus,
        remainingMs: Long,
        endTimeEpochMs: Long?,
    ): ActiveTimerEntity = ActiveTimerEntity(
        timerId = timerId,
        presetId = null,
        label = label,
        originalDurationMs = 60_000L,
        remainingMs = remainingMs,
        endTimeEpochMs = endTimeEpochMs,
        status = status,
        soundId = null,
        originDevice = DeviceOrigin.PHONE,
        updatedAtEpochMs = 1_700_000_000_000L,
    )
}
