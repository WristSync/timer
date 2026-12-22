package com.dev.wristsynctimer.timer

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import androidx.core.app.NotificationCompat
import androidx.test.core.app.ApplicationProvider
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
    fun ensureNotificationChannelsDeletesLegacyAndConfiguresHeadsUpRingingChannel() {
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
        assertEquals(NotificationManager.IMPORTANCE_LOW, activeChannel.importance)
        assertNull(activeChannel.sound)
        assertFalse(activeChannel.shouldVibrate())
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
}
