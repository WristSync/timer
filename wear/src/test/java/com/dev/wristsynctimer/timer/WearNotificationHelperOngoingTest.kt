package com.dev.wristsynctimer.timer

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import androidx.test.core.app.ApplicationProvider
import androidx.wear.ongoing.OngoingActivity
import androidx.wear.ongoing.Status
import com.dev.wristsynctimer.shared.database.ActiveTimerEntity
import com.dev.wristsynctimer.shared.model.DeviceOrigin
import com.dev.wristsynctimer.shared.model.TimerStatus
import com.dev.wristsynctimer.shared.timer.TimerNotificationContracts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
}
