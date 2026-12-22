package com.dev.wristsynctimer.timer

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.dev.wristsynctimer.shared.database.ActiveTimerDao
import com.dev.wristsynctimer.shared.database.ActiveTimerEntity
import com.dev.wristsynctimer.shared.database.WristSyncDatabase
import com.dev.wristsynctimer.shared.model.DeviceOrigin
import com.dev.wristsynctimer.shared.model.TimerStatus
import com.dev.wristsynctimer.shared.sync.TimerActionPayload
import com.dev.wristsynctimer.shared.sync.TimerSyncPublisher
import com.dev.wristsynctimer.shared.timer.ExactAlarmScheduleResult
import com.dev.wristsynctimer.shared.timer.LocalTimerController
import com.dev.wristsynctimer.shared.timer.TimerAlarmScheduler
import com.dev.wristsynctimer.shared.timer.TimerConflictResolver
import com.dev.wristsynctimer.shared.timer.TimerIntentContracts
import com.dev.wristsynctimer.shared.timer.TimerNotificationContracts
import com.dev.wristsynctimer.shared.timer.TimerRingingController
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class WearTimerActionReceiverTest {

    private lateinit var app: Application
    private lateinit var notificationManager: NotificationManager
    private lateinit var notificationHelper: NotificationHelper
    private lateinit var database: WristSyncDatabase
    private lateinit var activeTimerDao: ActiveTimerDao
    private lateinit var fakeRingingController: FakeRingingController
    private lateinit var fakeSyncPublisher: FakeSyncPublisher
    private lateinit var timerController: LocalTimerController

    private var fakeClockMs = 1_700_000_000_000L

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        notificationManager = app.getSystemService(NotificationManager::class.java)
        notificationHelper = NotificationHelper(
            context = app,
            epochClock = { fakeClockMs },
            elapsedRealtimeClock = { 50_000L },
        )
        database = Room.inMemoryDatabaseBuilder(app, WristSyncDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        activeTimerDao = database.activeTimerDao()
        fakeRingingController = FakeRingingController()
        fakeSyncPublisher = FakeSyncPublisher()
        timerController = LocalTimerController(
            activeTimerDao = activeTimerDao,
            deviceOrigin = DeviceOrigin.WEAR,
            alarmScheduler = FakeAlarmScheduler(),
            ringingController = fakeRingingController,
            notificationBridge = notificationHelper,
            conflictResolver = TimerConflictResolver(),
            clock = { fakeClockMs },
            syncPublisher = fakeSyncPublisher,
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun dismissAllRingingStopsAllRingingTimersCancelsBothNotificationsAndPreservesRunning() =
        runTest {
            val ring1 = timer("ring-1", TimerStatus.RINGING, endTime = null, remaining = 0L)
            val ring2 = timer(
                "ring-2",
                TimerStatus.RINGING,
                endTime = null,
                remaining = 0L,
                updatedAt = fakeClockMs + 1_000L,
            )
            val running = timer("run-1", TimerStatus.RUNNING, endTime = fakeClockMs + 60_000L)
            activeTimerDao.upsertAll(listOf(ring1, ring2, running))

            notificationHelper.notifyRinging(ring2, totalRingingCount = 2)
            notificationHelper.notifyRingingAlert(ring2, totalRingingCount = 2)

            TimerActionReceiver.executeAction(
                action = TimerIntentContracts.ACTION_DISMISS_ALL_RINGING,
                timerId = null,
                timerController = timerController,
                activeTimerDao = activeTimerDao,
                ringingController = fakeRingingController,
                notificationHelper = notificationHelper,
            )

            assertEquals(TimerStatus.DISMISSED, activeTimerDao.getById("ring-1")?.status)
            assertEquals(TimerStatus.DISMISSED, activeTimerDao.getById("ring-2")?.status)
            assertEquals(TimerStatus.RUNNING, activeTimerDao.getById("run-1")?.status)
            assertEquals(1, fakeRingingController.stopCount)
            assertFalse(hasRingingNotification())
            val publishedDismissIds = fakeSyncPublisher.publishedActions
                .filterIsInstance<TimerActionPayload.Dismiss>()
                .map { it.timerId }
                .toSet()
            assertEquals(setOf("ring-1", "ring-2"), publishedDismissIds)
        }

    @Test
    fun dismissSingleRingingTimerStopsRingingAndCancelsBothNotifications() = runTest {
        val ring1 = timer("ring-1", TimerStatus.RINGING, endTime = null, remaining = 0L)
        activeTimerDao.upsert(ring1)
        notificationHelper.notifyRinging(ring1, totalRingingCount = 1)
        notificationHelper.notifyRingingAlert(ring1, totalRingingCount = 1)

        TimerActionReceiver.executeAction(
            action = TimerIntentContracts.ACTION_TIMER_DISMISS,
            timerId = "ring-1",
            timerController = timerController,
            activeTimerDao = activeTimerDao,
            ringingController = fakeRingingController,
            notificationHelper = notificationHelper,
        )

        assertEquals(TimerStatus.DISMISSED, activeTimerDao.getById("ring-1")?.status)
        assertEquals(1, fakeRingingController.stopCount)
        assertFalse(hasRingingNotification())
    }

    @Test
    fun staleDismissStillStopsRingingAndCancelsBothNotificationsWhenNoneRemain() = runTest {
        val alreadyDismissed = timer(
            "stale-1",
            TimerStatus.DISMISSED,
            endTime = null,
            remaining = 0L,
        )
        activeTimerDao.upsert(alreadyDismissed)
        notificationHelper.notifyRinging(alreadyDismissed, totalRingingCount = 1)
        notificationHelper.notifyRingingAlert(alreadyDismissed, totalRingingCount = 1)
        assertTrue(hasRingingNotification())

        TimerActionReceiver.executeAction(
            action = TimerIntentContracts.ACTION_TIMER_DISMISS,
            timerId = "stale-1",
            timerController = timerController,
            activeTimerDao = activeTimerDao,
            ringingController = fakeRingingController,
            notificationHelper = notificationHelper,
        )

        assertEquals(1, fakeRingingController.stopCount)
        assertFalse(hasRingingNotification())
    }

    private fun hasRingingNotification(): Boolean =
        notificationManager.activeNotifications.any {
            it.id == TimerNotificationContracts.NOTIFICATION_ID_RINGING ||
                it.id == NotificationHelper.NOTIFICATION_ID_RINGING_ALERT
        }

    private fun timer(
        id: String,
        status: TimerStatus,
        originalDuration: Long = 180_000L,
        remaining: Long = originalDuration,
        endTime: Long? = fakeClockMs + originalDuration,
        updatedAt: Long = fakeClockMs,
    ) = ActiveTimerEntity(
        timerId = id,
        label = "Timer $id",
        originalDurationMs = originalDuration,
        remainingMs = remaining,
        endTimeEpochMs = endTime,
        status = status,
        originDevice = DeviceOrigin.WEAR,
        updatedAtEpochMs = updatedAt,
    )

    private class FakeAlarmScheduler : TimerAlarmScheduler {
        override fun canScheduleExactAlarms(): Boolean = true
        override fun scheduleTimerAlarm(
            timerId: String,
            triggerAtEpochMs: Long,
        ): ExactAlarmScheduleResult = ExactAlarmScheduleResult.SCHEDULED_EXACT
        override fun cancelTimerAlarm(timerId: String) = Unit
    }

    private class FakeRingingController : TimerRingingController {
        var stopCount = 0
        override fun startRinging(timer: ActiveTimerEntity, totalRingingCount: Int) = Unit
        override fun updateRinging(primaryTimer: ActiveTimerEntity, totalRingingCount: Int) = Unit
        override fun startRingingAfterRecovery(
            primaryTimer: ActiveTimerEntity,
            totalRingingCount: Int,
            isBootCompleted: Boolean,
        ) = Unit
        override fun stopRinging() {
            stopCount++
        }
    }

    private class FakeSyncPublisher : TimerSyncPublisher {
        val publishedActions = mutableListOf<TimerActionPayload>()
        override suspend fun publishLocalAction(action: TimerActionPayload) {
            publishedActions.add(action)
        }
        override suspend fun publishStateSnapshot(force: Boolean) = Unit
    }
}
