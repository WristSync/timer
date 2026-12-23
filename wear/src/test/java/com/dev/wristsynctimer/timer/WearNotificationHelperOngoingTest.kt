package com.dev.wristsynctimer.timer

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import androidx.core.app.NotificationCompat
import androidx.test.core.app.ApplicationProvider
import androidx.wear.ongoing.OngoingActivity
import androidx.wear.ongoing.Status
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
@Config(sdk = [35])
class WearNotificationHelperOngoingTest {

    private lateinit var app: Application
    private lateinit var notificationManager: NotificationManager
    private lateinit var helper: NotificationHelper

    private var nowEpochMs = 1_000_000L
    private var nowElapsedMs = 50_000L

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        notificationManager = app.getSystemService(NotificationManager::class.java)
        helper = NotificationHelper(
            context = app,
            epochClock = { nowEpochMs },
            elapsedRealtimeClock = { nowElapsedMs },
        )
    }

    @Test
    fun attachesOngoingActivityTimerPartOnlyToPrimaryRunningTimerAndClearsWhenIdle() {
        val soon = ActiveTimerEntity(
            timerId = "soon",
            label = "Tea",
            originalDurationMs = 180_000L,
            remainingMs = 180_000L,
            endTimeEpochMs = nowEpochMs + 60_000L,
            status = TimerStatus.RUNNING,
            originDevice = DeviceOrigin.WEAR,
            updatedAtEpochMs = nowEpochMs,
        )
        val later = soon.copy(
            timerId = "later",
            label = "Pasta",
            originalDurationMs = 600_000L,
            remainingMs = 600_000L,
            endTimeEpochMs = nowEpochMs + 300_000L,
        )

        helper.syncActiveTimerNotifications(listOf(soon, later))

        val ongoing = OngoingActivity.recoverOngoingActivity(app, NotificationHelper.ONGOING_ACTIVITY_ID)
        assertNotNull(ongoing)
        requireNotNull(ongoing)
        assertEquals(TimerNotificationContracts.activeNotificationTag("soon"), ongoing.tag)
        val status = ongoing.status
        assertNotNull(status)
        requireNotNull(status)
        val partName = status.partNames.single()
        val part = status.getPart(partName) as Status.TimerPart
        assertEquals(nowElapsedMs + 60_000L, part.timeZeroMillis)
        assertFalse(part.isPaused)
        assertEquals(180_000L, part.totalDurationMillis)

        // Exactly one posted active notification carries OngoingActivity metadata.
        val activeNotifications = notificationManager.activeNotifications
        assertEquals(2, activeNotifications.size)
        val laterSbn = activeNotifications.first {
            it.tag == TimerNotificationContracts.activeNotificationTag("later")
        }
        val recoveredLater = OngoingActivity.recoverOngoingActivity(app) { it.tag == laterSbn.tag }
        assertNull(recoveredLater)

        // Clearing active timers removes the OngoingActivity chip as well.
        helper.syncActiveTimerNotifications(emptyList())
        assertNull(OngoingActivity.recoverOngoingActivity(app, NotificationHelper.ONGOING_ACTIVITY_ID))
    }

    @Test
    fun attachesPausedOngoingActivityAndMarksNotificationOngoing() {
        val paused = ActiveTimerEntity(
            timerId = "paused-1",
            label = "Laundry",
            originalDurationMs = 1_800_000L,
            remainingMs = 420_000L,
            endTimeEpochMs = null,
            status = TimerStatus.PAUSED,
            originDevice = DeviceOrigin.WEAR,
            updatedAtEpochMs = nowEpochMs,
        )

        helper.syncActiveTimerNotifications(listOf(paused))

        val sbn = notificationManager.activeNotifications.single()
        assertTrue((sbn.notification.flags and Notification.FLAG_ONGOING_EVENT) != 0)
        assertNull(sbn.notification.deleteIntent)

        val ongoing = OngoingActivity.recoverOngoingActivity(app, NotificationHelper.ONGOING_ACTIVITY_ID)
        assertNotNull(ongoing)
        requireNotNull(ongoing)
        val status = ongoing.status
        assertNotNull(status)
        requireNotNull(status)
        val partName = status.partNames.single()
        val part = status.getPart(partName) as Status.TimerPart
        assertTrue(part.isPaused)
        assertEquals(nowElapsedMs, part.pausedAtMillis)
        assertEquals(nowElapsedMs + 420_000L, part.timeZeroMillis)
        assertEquals(1_800_000L, part.totalDurationMillis)
    }

    @Test
    fun ensureNotificationChannelsDeletesLegacyAndConfiguresHeadsUpRingingChannel() {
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
        assertEquals(NotificationManager.IMPORTANCE_LOW, activeChannel.importance)
        assertNull(activeChannel.sound)
        assertFalse(activeChannel.shouldVibrate())
    }

    @Test
    fun attachesRingingOngoingActivityAndConfiguresHeadsUpNotification() {
        val ringingTimer = ActiveTimerEntity(
            timerId = "ring-1",
            label = "Tea",
            originalDurationMs = 180_000L,
            remainingMs = 0L,
            endTimeEpochMs = null,
            status = TimerStatus.RINGING,
            originDevice = DeviceOrigin.WEAR,
            updatedAtEpochMs = nowEpochMs,
        )

        helper.notifyRinging(ringingTimer, totalRingingCount = 1)

        val sbn = notificationManager.activeNotifications.single {
            it.id == TimerNotificationContracts.NOTIFICATION_ID_RINGING
        }
        val notification = sbn.notification
        assertEquals(TimerNotificationContracts.CHANNEL_ID_RINGING_TIMERS, notification.channelId)
        assertNotEquals(NotificationCompat.GROUP_KEY_SILENT, notification.group)
        assertEquals(Notification.GROUP_ALERT_ALL, notification.groupAlertBehavior)
        assertEquals(NotificationCompat.CATEGORY_ALARM, notification.category)
        assertEquals(NotificationCompat.VISIBILITY_PUBLIC, notification.visibility)
        assertTrue((notification.flags and Notification.FLAG_ONGOING_EVENT) != 0)
        assertNotNull(notification.fullScreenIntent)

        val expectedFullScreenFlags = android.content.Intent.FLAG_ACTIVITY_NEW_TASK or
            android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP or
            android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP or
            android.content.Intent.FLAG_ACTIVITY_NO_USER_ACTION
        val fullScreenSavedIntent = Shadows.shadowOf(requireNotNull(notification.fullScreenIntent)).savedIntent
        assertEquals(
            "com.dev.wristsynctimer.presentation.MainActivity",
            fullScreenSavedIntent.component?.className,
        )
        assertEquals(expectedFullScreenFlags, fullScreenSavedIntent.flags)
        assertTrue(fullScreenSavedIntent.getBooleanExtra(TimerIntentContracts.EXTRA_OPEN_RINGING, false))
        assertEquals("ring-1", fullScreenSavedIntent.getStringExtra(TimerIntentContracts.EXTRA_TIMER_ID))

        val contentSavedIntent = Shadows.shadowOf(requireNotNull(notification.contentIntent)).savedIntent
        assertTrue((contentSavedIntent.flags and android.content.Intent.FLAG_ACTIVITY_NEW_TASK) != 0)
        assertTrue(contentSavedIntent.getBooleanExtra(TimerIntentContracts.EXTRA_OPEN_RINGING, false))

        val ongoing = OngoingActivity.recoverOngoingActivity(
            app,
            NotificationHelper.RINGING_ONGOING_ACTIVITY_ID,
        )
        assertNotNull(ongoing)
        requireNotNull(ongoing)
        assertEquals(TimerNotificationContracts.NOTIFICATION_ID_RINGING, ongoing.notificationId)
        assertNull(ongoing.tag)
        assertEquals(NotificationCompat.CATEGORY_ALARM, ongoing.category)
        assertEquals("Tea", ongoing.title)

        val status = requireNotNull(ongoing.status)
        val partName = status.partNames.single()
        val part = status.getPart(partName) as Status.TextPart
        assertEquals("Time's up", part.getText(app, nowElapsedMs).toString())

        val touchSavedIntent = Shadows.shadowOf(ongoing.touchIntent).savedIntent
        assertEquals(
            "com.dev.wristsynctimer.presentation.MainActivity",
            touchSavedIntent.component?.className,
        )
        assertTrue((touchSavedIntent.flags and android.content.Intent.FLAG_ACTIVITY_NEW_TASK) != 0)
        assertTrue(touchSavedIntent.getBooleanExtra(TimerIntentContracts.EXTRA_OPEN_RINGING, false))
        assertEquals("ring-1", touchSavedIntent.getStringExtra(TimerIntentContracts.EXTRA_TIMER_ID))

        helper.notifyRinging(ringingTimer, totalRingingCount = 2)
        val updatedOngoing = requireNotNull(
            OngoingActivity.recoverOngoingActivity(
                app,
                NotificationHelper.RINGING_ONGOING_ACTIVITY_ID,
            ),
        )
        val updatedStatus = requireNotNull(updatedOngoing.status)
        val updatedPart = updatedStatus.getPart(updatedStatus.partNames.single()) as Status.TextPart
        assertEquals("Time's up (+1 more)", updatedPart.getText(app, nowElapsedMs).toString())
    }

    @Test
    fun ringingOngoingActivityTakesPrecedenceOverRunningTimerAndFallsBackWhenStopped() {
        val t1 = ActiveTimerEntity(
            timerId = "t1",
            label = "Tea",
            originalDurationMs = 180_000L,
            remainingMs = 180_000L,
            endTimeEpochMs = nowEpochMs + 60_000L,
            status = TimerStatus.RUNNING,
            originDevice = DeviceOrigin.WEAR,
            updatedAtEpochMs = nowEpochMs,
        )
        val t2 = t1.copy(
            timerId = "t2",
            label = "Pasta",
            originalDurationMs = 600_000L,
            remainingMs = 600_000L,
            endTimeEpochMs = nowEpochMs + 300_000L,
        )

        helper.syncActiveTimerNotifications(listOf(t1, t2))
        val initialActiveOngoing = OngoingActivity.recoverOngoingActivity(
            app,
            NotificationHelper.ONGOING_ACTIVITY_ID,
        )
        assertNotNull(initialActiveOngoing)
        assertEquals(
            TimerNotificationContracts.activeNotificationTag("t1"),
            requireNotNull(initialActiveOngoing).tag,
        )

        val t1Ringing = t1.copy(
            status = TimerStatus.RINGING,
            remainingMs = 0L,
            endTimeEpochMs = null,
        )
        helper.notifyRinging(t1Ringing, totalRingingCount = 1)
        helper.syncActiveTimerNotifications(listOf(t1Ringing, t2))

        assertNotNull(
            OngoingActivity.recoverOngoingActivity(
                app,
                NotificationHelper.RINGING_ONGOING_ACTIVITY_ID,
            ),
        )
        assertNull(
            OngoingActivity.recoverOngoingActivity(
                app,
                NotificationHelper.ONGOING_ACTIVITY_ID,
            ),
        )
        assertTrue(
            notificationManager.activeNotifications.any {
                it.tag == TimerNotificationContracts.activeNotificationTag("t2")
            },
        )
        assertFalse(
            notificationManager.activeNotifications.any {
                it.tag == TimerNotificationContracts.activeNotificationTag("t1")
            },
        )

        helper.cancelRingingNotification()
        helper.syncActiveTimerNotifications(listOf(t2))

        assertNull(
            OngoingActivity.recoverOngoingActivity(
                app,
                NotificationHelper.RINGING_ONGOING_ACTIVITY_ID,
            ),
        )
        val fallbackActiveOngoing = OngoingActivity.recoverOngoingActivity(
            app,
            NotificationHelper.ONGOING_ACTIVITY_ID,
        )
        assertNotNull(fallbackActiveOngoing)
        assertEquals(
            TimerNotificationContracts.activeNotificationTag("t2"),
            requireNotNull(fallbackActiveOngoing).tag,
        )

        helper.syncActiveTimerNotifications(emptyList())
        assertNull(OngoingActivity.recoverOngoingActivity(app, NotificationHelper.ONGOING_ACTIVITY_ID))
        assertNull(
            OngoingActivity.recoverOngoingActivity(
                app,
                NotificationHelper.RINGING_ONGOING_ACTIVITY_ID,
            ),
        )
        assertNull(OngoingActivity.recoverOngoingActivity(app))
    }

    @Test
    fun postsNonOngoingRingingAlertNotificationAndCancelsWithRinging() {
        val ringingTimer = ActiveTimerEntity(
            timerId = "alert-1",
            label = "Eggs",
            originalDurationMs = 300_000L,
            remainingMs = 0L,
            endTimeEpochMs = null,
            status = TimerStatus.RINGING,
            originDevice = DeviceOrigin.WEAR,
            updatedAtEpochMs = nowEpochMs,
        )

        helper.notifyRinging(ringingTimer, totalRingingCount = 1)
        helper.notifyRingingAlert(ringingTimer, totalRingingCount = 1)

        val alertSbn = notificationManager.activeNotifications.single {
            it.id == NotificationHelper.NOTIFICATION_ID_RINGING_ALERT
        }
        val alertNotification = alertSbn.notification
        assertEquals(TimerNotificationContracts.CHANNEL_ID_RINGING_TIMERS, alertNotification.channelId)
        assertEquals(NotificationCompat.CATEGORY_ALARM, alertNotification.category)
        assertEquals(NotificationCompat.VISIBILITY_PUBLIC, alertNotification.visibility)
        assertEquals(0, alertNotification.flags and Notification.FLAG_ONGOING_EVENT)
        assertTrue((alertNotification.flags and Notification.FLAG_AUTO_CANCEL) != 0)
        assertNotEquals(NotificationCompat.GROUP_KEY_SILENT, alertNotification.group)
        assertEquals(Notification.GROUP_ALERT_ALL, alertNotification.groupAlertBehavior)
        assertEquals(2, alertNotification.actions.size)

        val expectedFullScreenFlags = android.content.Intent.FLAG_ACTIVITY_NEW_TASK or
            android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP or
            android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP or
            android.content.Intent.FLAG_ACTIVITY_NO_USER_ACTION
        val fullScreenSavedIntent = Shadows.shadowOf(requireNotNull(alertNotification.fullScreenIntent)).savedIntent
        assertEquals(expectedFullScreenFlags, fullScreenSavedIntent.flags)
        assertTrue(fullScreenSavedIntent.getBooleanExtra(TimerIntentContracts.EXTRA_OPEN_RINGING, false))
        assertEquals("alert-1", fullScreenSavedIntent.getStringExtra(TimerIntentContracts.EXTRA_TIMER_ID))

        assertNull(
            OngoingActivity.recoverOngoingActivity(app) {
                it.notificationId == NotificationHelper.NOTIFICATION_ID_RINGING_ALERT
            },
        )
        assertNotNull(
            OngoingActivity.recoverOngoingActivity(
                app,
                NotificationHelper.RINGING_ONGOING_ACTIVITY_ID,
            ),
        )

        helper.cancelRingingAlertNotification()
        assertFalse(
            notificationManager.activeNotifications.any {
                it.id == NotificationHelper.NOTIFICATION_ID_RINGING_ALERT
            },
        )
        assertTrue(
            notificationManager.activeNotifications.any {
                it.id == TimerNotificationContracts.NOTIFICATION_ID_RINGING
            },
        )
        assertNotNull(
            OngoingActivity.recoverOngoingActivity(
                app,
                NotificationHelper.RINGING_ONGOING_ACTIVITY_ID,
            ),
        )

        helper.notifyRingingAlert(ringingTimer, totalRingingCount = 1)
        helper.cancelRingingNotification()
        assertFalse(
            notificationManager.activeNotifications.any {
                it.id == NotificationHelper.NOTIFICATION_ID_RINGING_ALERT ||
                    it.id == TimerNotificationContracts.NOTIFICATION_ID_RINGING
            },
        )
        assertNull(
            OngoingActivity.recoverOngoingActivity(
                app,
                NotificationHelper.RINGING_ONGOING_ACTIVITY_ID,
            ),
        )
    }

    @Test
    fun singleAndMultipleRingingNotificationsWireFreshDismissAndStopAllActions() {
        val timer1 = ActiveTimerEntity(
            timerId = "t1",
            label = "Tea",
            originalDurationMs = 180_000L,
            remainingMs = 0L,
            endTimeEpochMs = null,
            status = TimerStatus.RINGING,
            originDevice = DeviceOrigin.WEAR,
            updatedAtEpochMs = nowEpochMs,
        )
        val timer2 = timer1.copy(
            timerId = "t2",
            label = "Pasta",
            updatedAtEpochMs = nowEpochMs + 1_000L,
        )

        helper.notifyRinging(timer1, totalRingingCount = 1)
        helper.notifyRingingAlert(timer1, totalRingingCount = 1)
        val singleOngoing = notificationManager.activeNotifications.single {
            it.id == TimerNotificationContracts.NOTIFICATION_ID_RINGING
        }.notification
        val singleAlert = notificationManager.activeNotifications.single {
            it.id == NotificationHelper.NOTIFICATION_ID_RINGING_ALERT
        }.notification

        for (notification in listOf(singleOngoing, singleAlert)) {
            assertEquals("Dismiss", notification.actions[0].title.toString())
            val dismissIntent = Shadows.shadowOf(notification.actions[0].actionIntent).savedIntent
            assertEquals(TimerIntentContracts.ACTION_TIMER_DISMISS, dismissIntent.action)
            assertEquals(
                TimerIntentContracts.timerActionDataUri(TimerIntentContracts.ACTION_TIMER_DISMISS, "t1"),
                dismissIntent.data,
            )
            assertEquals("t1", dismissIntent.getStringExtra(TimerIntentContracts.EXTRA_TIMER_ID))
        }
        val firstAlertDismissPi = singleAlert.actions[0].actionIntent

        helper.notifyRinging(timer2, totalRingingCount = 1)
        helper.notifyRingingAlert(timer2, totalRingingCount = 1)
        val refreshedAlert = notificationManager.activeNotifications.single {
            it.id == NotificationHelper.NOTIFICATION_ID_RINGING_ALERT
        }.notification
        val refreshedDismissPi = refreshedAlert.actions[0].actionIntent
        assertNotEquals(firstAlertDismissPi, refreshedDismissPi)
        val refreshedDismissIntent = Shadows.shadowOf(refreshedDismissPi).savedIntent
        assertEquals("t2", refreshedDismissIntent.getStringExtra(TimerIntentContracts.EXTRA_TIMER_ID))

        helper.notifyRinging(timer2, totalRingingCount = 2)
        helper.notifyRingingAlert(timer2, totalRingingCount = 2)
        val multiOngoing = notificationManager.activeNotifications.single {
            it.id == TimerNotificationContracts.NOTIFICATION_ID_RINGING
        }.notification
        val multiAlert = notificationManager.activeNotifications.single {
            it.id == NotificationHelper.NOTIFICATION_ID_RINGING_ALERT
        }.notification

        for (notification in listOf(multiOngoing, multiAlert)) {
            assertEquals("Stop all", notification.actions[0].title.toString())
            val stopAllIntent = Shadows.shadowOf(notification.actions[0].actionIntent).savedIntent
            assertEquals(TimerIntentContracts.ACTION_DISMISS_ALL_RINGING, stopAllIntent.action)
            assertEquals("Restart", notification.actions[1].title.toString())
            val restartIntent = Shadows.shadowOf(notification.actions[1].actionIntent).savedIntent
            assertEquals(TimerIntentContracts.ACTION_TIMER_RESTART, restartIntent.action)
            assertEquals("t2", restartIntent.getStringExtra(TimerIntentContracts.EXTRA_TIMER_ID))
        }
    }

    @Test
    fun syncRingingNotificationsKeepsAlert1002UpdatedAcrossBackToBackAndUpdateActions() {
        val timer1 = ActiveTimerEntity(
            timerId = "t1",
            label = "Tea",
            originalDurationMs = 180_000L,
            remainingMs = 0L,
            endTimeEpochMs = null,
            status = TimerStatus.RINGING,
            originDevice = DeviceOrigin.WEAR,
            updatedAtEpochMs = nowEpochMs,
        )
        val timer2 = timer1.copy(
            timerId = "t2",
            label = "Pasta",
            updatedAtEpochMs = nowEpochMs + 1_000L,
        )

        RingingService.syncRingingNotifications(
            notificationHelper = helper,
            action = TimerIntentContracts.ACTION_RINGING_START,
            targetTimer = timer1,
            totalRingingCount = 1,
        )
        RingingService.syncRingingNotifications(
            notificationHelper = helper,
            action = TimerIntentContracts.ACTION_RINGING_START,
            targetTimer = timer2,
            totalRingingCount = 2,
        )
        val alertAfterSecond = notificationManager.activeNotifications.single {
            it.id == NotificationHelper.NOTIFICATION_ID_RINGING_ALERT
        }.notification
        assertEquals("Pasta", alertAfterSecond.extras.getString(Notification.EXTRA_TITLE))
        assertEquals("Stop all", alertAfterSecond.actions[0].title.toString())
        assertEquals(0, alertAfterSecond.flags and Notification.FLAG_ONLY_ALERT_ONCE)

        RingingService.syncRingingNotifications(
            notificationHelper = helper,
            action = TimerIntentContracts.ACTION_RINGING_UPDATE,
            targetTimer = timer1,
            totalRingingCount = 1,
        )
        val ongoingAfterUpdate = notificationManager.activeNotifications.single {
            it.id == TimerNotificationContracts.NOTIFICATION_ID_RINGING
        }.notification
        val alertAfterUpdate = notificationManager.activeNotifications.single {
            it.id == NotificationHelper.NOTIFICATION_ID_RINGING_ALERT
        }.notification

        for (notification in listOf(ongoingAfterUpdate, alertAfterUpdate)) {
            assertEquals("Tea", notification.extras.getString(Notification.EXTRA_TITLE))
            assertEquals("Time's up", notification.extras.getString(Notification.EXTRA_TEXT))
            assertEquals("Dismiss", notification.actions[0].title.toString())
            val dismissIntent = Shadows.shadowOf(notification.actions[0].actionIntent).savedIntent
            assertEquals(TimerIntentContracts.ACTION_TIMER_DISMISS, dismissIntent.action)
            assertEquals("t1", dismissIntent.getStringExtra(TimerIntentContracts.EXTRA_TIMER_ID))
        }
        assertTrue((alertAfterUpdate.flags and Notification.FLAG_ONLY_ALERT_ONCE) != 0)
    }
}
