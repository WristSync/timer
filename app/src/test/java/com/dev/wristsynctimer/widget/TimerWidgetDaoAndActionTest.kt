package com.dev.wristsynctimer.widget

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import android.content.Intent
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.dev.wristsynctimer.MainActivity
import com.dev.wristsynctimer.shared.database.ActiveTimerDao
import com.dev.wristsynctimer.shared.database.ActiveTimerEntity
import com.dev.wristsynctimer.shared.database.CustomSoundDao
import com.dev.wristsynctimer.shared.database.CustomSoundEntity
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
import com.dev.wristsynctimer.shared.timer.TimerNotificationBridge
import com.dev.wristsynctimer.shared.timer.TimerNotificationContracts
import com.dev.wristsynctimer.shared.timer.TimerRingingController
import com.dev.wristsynctimer.timer.NotificationHelper
import com.dev.wristsynctimer.timer.TimerActionReceiver
import kotlinx.coroutines.test.runTest
import org.junit.After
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
class TimerWidgetDaoAndActionTest {

    private lateinit var app: Application
    private lateinit var database: WristSyncDatabase
    private lateinit var activeTimerDao: ActiveTimerDao
    private lateinit var customSoundDao: CustomSoundDao
    private lateinit var fakeAlarmScheduler: FakeAlarmScheduler
    private lateinit var fakeRingingController: FakeRingingController
    private lateinit var fakeSyncPublisher: FakeSyncPublisher
    private lateinit var fakeWidgetRefresher: FakeWidgetRefresher
    private lateinit var timerController: LocalTimerController

    private var fakeClockMs = 1_700_000_000_000L
    private var nextGeneratedId = 1

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(app, WristSyncDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        activeTimerDao = database.activeTimerDao()
        customSoundDao = database.customSoundDao()
        fakeAlarmScheduler = FakeAlarmScheduler()
        fakeRingingController = FakeRingingController()
        fakeSyncPublisher = FakeSyncPublisher()
        fakeWidgetRefresher = FakeWidgetRefresher()

        val bridge = PhoneTimerNotificationAndWidgetBridge(
            notificationBridge = object : TimerNotificationBridge {
                override fun syncActiveTimerNotifications(activeTimers: List<ActiveTimerEntity>) =
                    Unit
            },
            widgetRefresher = fakeWidgetRefresher,
        )
        timerController = LocalTimerController(
            activeTimerDao = activeTimerDao,
            deviceOrigin = DeviceOrigin.PHONE,
            alarmScheduler = fakeAlarmScheduler,
            ringingController = fakeRingingController,
            notificationBridge = bridge,
            conflictResolver = TimerConflictResolver(uuidProvider = { "gen-${nextGeneratedId++}" }),
            clock = { fakeClockMs },
            syncPublisher = fakeSyncPublisher,
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun loadRows_queriesRoomInStrictWidgetOrderAndCapsRecentAtFive() = runTest {
        activeTimerDao.upsertAll(
            listOf(
                timer("ring-2", TimerStatus.RINGING, endTime = fakeClockMs - 1_000L, remaining = 0L, updatedAt = fakeClockMs + 20L),
                timer("ring-1", TimerStatus.RINGING, endTime = fakeClockMs - 5_000L, remaining = 0L, updatedAt = fakeClockMs + 10L),
                timer("run-long", TimerStatus.RUNNING, endTime = fakeClockMs + 300_000L, updatedAt = fakeClockMs + 30L),
                timer("run-mid", TimerStatus.RUNNING, endTime = fakeClockMs + 180_000L, updatedAt = fakeClockMs + 40L),
                timer("run-short", TimerStatus.RUNNING, endTime = fakeClockMs + 60_000L, updatedAt = fakeClockMs + 50L),
                timer("paused-old", TimerStatus.PAUSED, endTime = null, remaining = 45_000L, updatedAt = fakeClockMs + 10L),
                timer("paused-new", TimerStatus.PAUSED, endTime = null, remaining = 90_000L, updatedAt = fakeClockMs + 60L),
                timer("tombstone", TimerStatus.DISMISSED, originalDuration = 0L, endTime = null, remaining = 0L, updatedAt = fakeClockMs + 999_000L),
            ) + (1..6).map { idx ->
                timer(
                    id = "recent-$idx",
                    status = if (idx % 2 == 0) TimerStatus.DISMISSED else TimerStatus.CANCELLED,
                    endTime = null,
                    remaining = 0L,
                    updatedAt = fakeClockMs + idx * 1_000L,
                )
            },
        )

        val rows = TimerWidgetItemPlanner.loadRows(activeTimerDao)

        assertEquals(
            listOf(
                "ring-1",
                "ring-2",
                "run-short",
                "run-mid",
                "run-long",
                "paused-new",
                "paused-old",
                "recent-6",
                "recent-5",
                "recent-4",
                "recent-3",
                "recent-2",
            ),
            rows.map { it.timerId },
        )
    }

    @Test
    fun executeAction_stopOnRingingTimerStopsRingingPersistsDismissedSyncsAndRefreshes() = runTest {
        activeTimerDao.upsert(
            timer("ring-1", TimerStatus.RINGING, endTime = null, remaining = 0L, updatedAt = fakeClockMs),
        )

        TimerActionReceiver.executeAction(
            action = TimerIntentContracts.ACTION_TIMER_DISMISS,
            timerId = "ring-1",
            timerController = timerController,
            activeTimerDao = activeTimerDao,
            customSoundDao = customSoundDao,
            widgetRefresher = fakeWidgetRefresher,
        )

        assertEquals(1, fakeRingingController.stopCount)
        assertEquals(TimerStatus.DISMISSED, activeTimerDao.getById("ring-1")?.status)
        assertEquals(1, fakeWidgetRefresher.refreshCount)
        val published = fakeSyncPublisher.publishedActions.single() as TimerActionPayload.Dismiss
        assertEquals("ring-1", published.timerId)
        assertEquals(TimerStatus.DISMISSED, published.terminalStatus)
    }

    @Test
    fun executeAction_restartOnRingingTimerStopsRingingCreatesFreshUuidTimerAndSyncs() = runTest {
        activeTimerDao.upsert(
            timer(
                id = "ring-1",
                label = "Pasta",
                status = TimerStatus.RINGING,
                originalDuration = 480_000L,
                endTime = null,
                remaining = 0L,
                updatedAt = fakeClockMs,
            ),
        )

        TimerActionReceiver.executeAction(
            action = TimerIntentContracts.ACTION_TIMER_RESTART,
            timerId = "ring-1",
            timerController = timerController,
            activeTimerDao = activeTimerDao,
            customSoundDao = customSoundDao,
            widgetRefresher = fakeWidgetRefresher,
        )

        assertEquals(1, fakeRingingController.stopCount)
        assertEquals(TimerStatus.DISMISSED, activeTimerDao.getById("ring-1")?.status)
        val active = activeTimerDao.getActiveTimers().single()
        assertEquals("gen-1", active.timerId)
        assertNotEquals("ring-1", active.timerId)
        assertEquals("Pasta", active.label)
        assertEquals(480_000L, active.originalDurationMs)
        assertEquals(TimerStatus.RUNNING, active.status)
        assertEquals(1, fakeWidgetRefresher.refreshCount)
        assertTrue(fakeSyncPublisher.publishedActions.single() is TimerActionPayload.Restart)
    }

    @Test
    fun executeAction_pauseResumeAndDismissPausedTimerUpdateRoomSyncAndRefresh() = runTest {
        val started = timerController.startTimer(label = "Tea", durationMs = 180_000L)
        fakeClockMs += 30_000L

        TimerActionReceiver.executeAction(
            action = TimerIntentContracts.ACTION_TIMER_PAUSE,
            timerId = started.timerId,
            timerController = timerController,
            activeTimerDao = activeTimerDao,
            customSoundDao = customSoundDao,
            widgetRefresher = fakeWidgetRefresher,
        )
        val paused = activeTimerDao.getById(started.timerId)
        assertEquals(TimerStatus.PAUSED, paused?.status)
        assertEquals(150_000L, paused?.remainingMs)

        TimerActionReceiver.executeAction(
            action = TimerIntentContracts.ACTION_TIMER_RESUME,
            timerId = started.timerId,
            timerController = timerController,
            activeTimerDao = activeTimerDao,
            customSoundDao = customSoundDao,
            widgetRefresher = fakeWidgetRefresher,
        )
        assertEquals(TimerStatus.RUNNING, activeTimerDao.getById(started.timerId)?.status)

        TimerActionReceiver.executeAction(
            action = TimerIntentContracts.ACTION_TIMER_PAUSE,
            timerId = started.timerId,
            timerController = timerController,
            activeTimerDao = activeTimerDao,
            customSoundDao = customSoundDao,
            widgetRefresher = fakeWidgetRefresher,
        )
        TimerActionReceiver.executeAction(
            action = TimerIntentContracts.ACTION_TIMER_DISMISS,
            timerId = started.timerId,
            timerController = timerController,
            activeTimerDao = activeTimerDao,
            customSoundDao = customSoundDao,
            widgetRefresher = fakeWidgetRefresher,
        )

        val dismissed = activeTimerDao.getById(started.timerId)
        assertEquals(TimerStatus.CANCELLED, dismissed?.status)
        assertEquals(5, fakeWidgetRefresher.refreshCount)
        assertEquals(5, fakeSyncPublisher.publishedActions.size)
        assertTrue(fakeSyncPublisher.publishedActions.last() is TimerActionPayload.Dismiss)
    }

    @Test
    fun executeAction_restartRecentCreatesFreshUuidAndValidatesCustomSound() = runTest {
        customSoundDao.upsert(
            CustomSoundEntity(
                soundId = "sound-keep",
                displayName = "Chime",
                localFileName = "sound-keep.mp3",
                sha256 = "abc",
                updatedAtEpochMs = fakeClockMs,
            ),
        )
        activeTimerDao.upsertAll(
            listOf(
                timer(
                    id = "recent-keep",
                    label = "Laundry",
                    status = TimerStatus.DISMISSED,
                    originalDuration = 900_000L,
                    remaining = 0L,
                    endTime = null,
                    soundId = "sound-keep",
                    updatedAt = fakeClockMs - 10_000L,
                ),
                timer(
                    id = "recent-deleted-sound",
                    label = "   ",
                    status = TimerStatus.CANCELLED,
                    originalDuration = 120_000L,
                    remaining = 0L,
                    endTime = null,
                    soundId = "sound-missing",
                    updatedAt = fakeClockMs - 5_000L,
                ),
            ),
        )

        TimerActionReceiver.executeAction(
            action = TimerActionReceiver.ACTION_TIMER_RESTART_RECENT,
            timerId = "recent-keep",
            timerController = timerController,
            activeTimerDao = activeTimerDao,
            customSoundDao = customSoundDao,
            widgetRefresher = fakeWidgetRefresher,
        )
        TimerActionReceiver.executeAction(
            action = TimerActionReceiver.ACTION_TIMER_RESTART_RECENT,
            timerId = "recent-deleted-sound",
            timerController = timerController,
            activeTimerDao = activeTimerDao,
            customSoundDao = customSoundDao,
            widgetRefresher = fakeWidgetRefresher,
        )

        val restartedKeep = activeTimerDao.getById("gen-1")
        assertNotNull(restartedKeep)
        assertEquals("Laundry", restartedKeep?.label)
        assertEquals(900_000L, restartedKeep?.originalDurationMs)
        assertEquals("sound-keep", restartedKeep?.soundId)
        assertEquals(TimerStatus.RUNNING, restartedKeep?.status)

        val restartedMissing = activeTimerDao.getById("gen-2")
        assertNotNull(restartedMissing)
        assertEquals("Timer", restartedMissing?.label)
        assertEquals(120_000L, restartedMissing?.originalDurationMs)
        assertNull(restartedMissing?.soundId)
        assertEquals(TimerStatus.RUNNING, restartedMissing?.status)

        assertEquals(2, fakeWidgetRefresher.refreshCount)
        assertEquals(2, fakeSyncPublisher.publishedActions.size)
        assertTrue(fakeSyncPublisher.publishedActions.all { it is TimerActionPayload.Start })
    }

    @Test
    fun executeAction_staleOrMissingTimerRefreshesWidgets() = runTest {
        TimerActionReceiver.executeAction(
            action = TimerIntentContracts.ACTION_TIMER_PAUSE,
            timerId = "missing",
            timerController = timerController,
            activeTimerDao = activeTimerDao,
            customSoundDao = customSoundDao,
            widgetRefresher = fakeWidgetRefresher,
        )
        TimerActionReceiver.executeAction(
            action = TimerIntentContracts.ACTION_TIMER_DISMISS,
            timerId = "missing",
            timerController = timerController,
            activeTimerDao = activeTimerDao,
            customSoundDao = customSoundDao,
            widgetRefresher = fakeWidgetRefresher,
        )
        TimerActionReceiver.executeAction(
            action = TimerActionReceiver.ACTION_TIMER_RESTART_RECENT,
            timerId = "missing",
            timerController = timerController,
            activeTimerDao = activeTimerDao,
            customSoundDao = customSoundDao,
            widgetRefresher = fakeWidgetRefresher,
        )

        assertEquals(3, fakeWidgetRefresher.refreshCount)
        assertTrue(fakeSyncPublisher.publishedActions.isEmpty())
    }

    @Test
    fun onReceive_openAppActionStartsMainActivitySynchronouslyWithTimerId() {
        val receiver = TimerActionReceiver()
        val intent = Intent(app, TimerActionReceiver::class.java).apply {
            action = TimerActionReceiver.ACTION_WIDGET_OPEN_APP
            putExtra(TimerIntentContracts.EXTRA_TIMER_ID, "timer-42")
        }

        receiver.onReceive(app, intent)

        val startedIntent = Shadows.shadowOf(app).nextStartedActivity
        assertNotNull(startedIntent)
        assertEquals(MainActivity::class.java.name, startedIntent.component?.className)
        assertEquals("timer-42", startedIntent.getStringExtra(TimerIntentContracts.EXTRA_TIMER_ID))
        assertTrue((startedIntent.flags and Intent.FLAG_ACTIVITY_NEW_TASK) != 0)
        assertTrue((startedIntent.flags and Intent.FLAG_ACTIVITY_SINGLE_TOP) != 0)
        assertTrue((startedIntent.flags and Intent.FLAG_ACTIVITY_CLEAR_TOP) != 0)
    }

    @Test
    fun executeAction_dismissAllRingingStopsAllRingingCancelsNotificationAndPreservesRunning() =
        runTest {
            Shadows.shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
            val notificationManager = app.getSystemService(NotificationManager::class.java)
            val notificationHelper = NotificationHelper(app)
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

            TimerActionReceiver.executeAction(
                action = TimerIntentContracts.ACTION_DISMISS_ALL_RINGING,
                timerId = null,
                timerController = timerController,
                activeTimerDao = activeTimerDao,
                customSoundDao = customSoundDao,
                widgetRefresher = fakeWidgetRefresher,
                ringingController = fakeRingingController,
                notificationHelper = notificationHelper,
            )

            assertEquals(TimerStatus.DISMISSED, activeTimerDao.getById("ring-1")?.status)
            assertEquals(TimerStatus.DISMISSED, activeTimerDao.getById("ring-2")?.status)
            assertEquals(TimerStatus.RUNNING, activeTimerDao.getById("run-1")?.status)
            assertEquals(1, fakeRingingController.stopCount)
            assertFalse(
                notificationManager.activeNotifications.any {
                    it.id == TimerNotificationContracts.NOTIFICATION_ID_RINGING
                },
            )
            assertTrue(fakeWidgetRefresher.refreshCount >= 1)
            val publishedDismissIds = fakeSyncPublisher.publishedActions
                .filterIsInstance<TimerActionPayload.Dismiss>()
                .map { it.timerId }
                .toSet()
            assertEquals(setOf("ring-1", "ring-2"), publishedDismissIds)
        }

    @Test
    fun executeAction_staleDismissStopsRingingAndCancelsNotificationWhenNoneRinging() = runTest {
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val notificationManager = app.getSystemService(NotificationManager::class.java)
        val notificationHelper = NotificationHelper(app)
        val stale = timer("stale-1", TimerStatus.DISMISSED, endTime = null, remaining = 0L)
        activeTimerDao.upsert(stale)
        notificationHelper.notifyRinging(stale, totalRingingCount = 1)

        TimerActionReceiver.executeAction(
            action = TimerIntentContracts.ACTION_TIMER_DISMISS,
            timerId = "stale-1",
            timerController = timerController,
            activeTimerDao = activeTimerDao,
            customSoundDao = customSoundDao,
            widgetRefresher = fakeWidgetRefresher,
            ringingController = fakeRingingController,
            notificationHelper = notificationHelper,
        )

        assertEquals(1, fakeRingingController.stopCount)
        assertEquals(1, fakeWidgetRefresher.refreshCount)
        assertFalse(
            notificationManager.activeNotifications.any {
                it.id == TimerNotificationContracts.NOTIFICATION_ID_RINGING
            },
        )
    }

    private fun timer(
        id: String,
        status: TimerStatus,
        label: String = "Timer $id",
        originalDuration: Long = 300_000L,
        remaining: Long = originalDuration,
        endTime: Long? = fakeClockMs + originalDuration,
        soundId: String? = null,
        updatedAt: Long = fakeClockMs,
    ): ActiveTimerEntity = ActiveTimerEntity(
        timerId = id,
        presetId = null,
        label = label,
        originalDurationMs = originalDuration,
        remainingMs = remaining,
        endTimeEpochMs = endTime,
        status = status,
        soundId = soundId,
        originDevice = DeviceOrigin.PHONE,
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

    private class FakeWidgetRefresher : PhoneWidgetRefresher {
        var refreshCount = 0
        override fun refreshWidgets() {
            refreshCount++
        }
    }
}
