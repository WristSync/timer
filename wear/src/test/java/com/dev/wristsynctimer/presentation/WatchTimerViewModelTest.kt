package com.dev.wristsynctimer.presentation

import com.dev.wristsynctimer.permissions.WatchPermissionChecker
import com.dev.wristsynctimer.permissions.WatchPermissionStatus
import com.dev.wristsynctimer.shared.database.ActiveTimerDao
import com.dev.wristsynctimer.shared.database.ActiveTimerEntity
import com.dev.wristsynctimer.shared.database.TimerPresetDao
import com.dev.wristsynctimer.shared.database.TimerPresetEntity
import com.dev.wristsynctimer.shared.model.DeviceOrigin
import com.dev.wristsynctimer.shared.model.TimerStatus
import com.dev.wristsynctimer.shared.timer.ExactAlarmScheduleResult
import com.dev.wristsynctimer.shared.timer.LocalTimerController
import com.dev.wristsynctimer.shared.timer.TimerAlarmScheduler
import com.dev.wristsynctimer.shared.timer.TimerConflictResolver
import com.dev.wristsynctimer.shared.timer.TimerNotificationBridge
import com.dev.wristsynctimer.shared.timer.TimerRingingController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class WatchTimerViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var activeTimerDao: FakeActiveTimerDao
    private lateinit var presetDao: FakeTimerPresetDao
    private lateinit var permissionChecker: FakeWatchPermissionChecker
    private lateinit var timerController: LocalTimerController
    private lateinit var viewModel: WatchTimerViewModel

    private var nowMs = 1_000_000L
    private var nextId = 1
    private var permissionGrantedSyncCount = 0

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        activeTimerDao = FakeActiveTimerDao()
        presetDao = FakeTimerPresetDao()
        permissionChecker = FakeWatchPermissionChecker(
            WatchPermissionStatus(
                needsPostNotifications = true,
                needsFullScreenIntentSettings = true,
            ),
        )
        permissionGrantedSyncCount = 0
        timerController = LocalTimerController(
            activeTimerDao = activeTimerDao,
            deviceOrigin = DeviceOrigin.WEAR,
            alarmScheduler = NoOpAlarmScheduler,
            ringingController = NoOpRingingController,
            notificationBridge = NoOpNotificationBridge,
            conflictResolver = TimerConflictResolver { "timer-${nextId++}" },
            clock = { nowMs },
        )
        viewModel = WatchTimerViewModel(
            timerController = timerController,
            timerPresetDao = presetDao,
            permissionChecker = permissionChecker,
            onNotificationsPermissionGranted = { permissionGrantedSyncCount++ },
            ioDispatcher = testDispatcher,
        )
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun observesTombstoneFilteredTimersDuplicateLabelsAndPresets() = runTest(testDispatcher) {
        val collector = launch { viewModel.uiState.collect {} }
        advanceUntilIdle()

        activeTimerDao.upsertAll(
            listOf(
                ActiveTimerEntity(
                    timerId = "dup-1",
                    label = "Laundry",
                    originalDurationMs = 1_800_000L,
                    remainingMs = 1_800_000L,
                    endTimeEpochMs = nowMs + 1_800_000L,
                    status = TimerStatus.RUNNING,
                    originDevice = DeviceOrigin.WEAR,
                    updatedAtEpochMs = nowMs,
                ),
                ActiveTimerEntity(
                    timerId = "dup-2",
                    label = "Laundry",
                    originalDurationMs = 900_000L,
                    remainingMs = 900_000L,
                    endTimeEpochMs = nowMs + 900_000L,
                    status = TimerStatus.RUNNING,
                    originDevice = DeviceOrigin.PHONE,
                    updatedAtEpochMs = nowMs,
                ),
                ActiveTimerEntity(
                    timerId = "gone",
                    label = "Old",
                    originalDurationMs = 60_000L,
                    remainingMs = 0L,
                    endTimeEpochMs = null,
                    status = TimerStatus.DISMISSED,
                    originDevice = DeviceOrigin.WEAR,
                    updatedAtEpochMs = nowMs,
                ),
            ),
        )
        presetDao.upsert(
            TimerPresetEntity("p1", "Tea", 180_000L, isFavorite = true, updatedAtEpochMs = nowMs),
        )
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertTrue(state.isLoaded)
        assertEquals(listOf("dup-2", "dup-1"), state.activeTimers.map { it.timerId })
        assertEquals(1, state.presets.size)
        assertEquals(1, state.favoritePresets.size)
        assertTrue(state.hasRunningTimers)
        collector.cancel()
    }

    @Test
    fun startPresetByIdAndAdHocValidationWorkCleanly() = runTest(testDispatcher) {
        val collector = launch { viewModel.uiState.collect {} }
        presetDao.upsert(
            TimerPresetEntity("p-tea", "Tea", 180_000L, isFavorite = true, updatedAtEpochMs = nowMs),
        )
        advanceUntilIdle()

        viewModel.startPresetById("missing")
        viewModel.startAdHocTimer(0L)
        viewModel.startAdHocTimer(-5_000L)
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.activeTimers.isEmpty())

        viewModel.startPresetById("p-tea")
        viewModel.startAdHocTimer(300_000L, label = "  ")
        advanceUntilIdle()

        val timers = viewModel.uiState.value.activeTimers
        assertEquals(2, timers.size)
        assertEquals("Tea", timers[0].label)
        assertEquals("p-tea", timers[0].presetId)
        assertEquals("Timer", timers[1].label)
        assertEquals(300_000L, timers[1].originalDurationMs)
        collector.cancel()
    }

    @Test
    fun pauseResumeRestartUsesFreshUuidAndDismissDistinguishesTerminalStatus() = runTest(testDispatcher) {
        val collector = launch { viewModel.uiState.collect {} }
        viewModel.startAdHocTimer(60_000L, label = "Boil")
        advanceUntilIdle()

        val original = viewModel.uiState.value.activeTimers.single()
        nowMs += 15_000L
        viewModel.pauseTimer(original.timerId)
        advanceUntilIdle()
        val paused = viewModel.uiState.value.activeTimers.single()
        assertEquals(TimerStatus.PAUSED, paused.status)
        assertEquals(45_000L, paused.remainingMs)

        viewModel.resumeTimer(original.timerId)
        advanceUntilIdle()
        val resumed = viewModel.uiState.value.activeTimers.single()
        assertEquals(TimerStatus.RUNNING, resumed.status)

        viewModel.restartTimer(original.timerId)
        advanceUntilIdle()
        val restarted = viewModel.uiState.value.activeTimers.single()
        assertNotEquals(original.timerId, restarted.timerId)
        assertEquals(TimerStatus.CANCELLED, activeTimerDao.getById(original.timerId)?.status)

        // Dismiss running timer -> CANCELLED
        viewModel.dismissTimer(restarted)
        advanceUntilIdle()
        assertEquals(TimerStatus.CANCELLED, activeTimerDao.getById(restarted.timerId)?.status)
        assertTrue(viewModel.uiState.value.activeTimers.isEmpty())

        // Expire two timers and verify stopAllRingingTimers marks both DISMISSED
        viewModel.startAdHocTimer(10_000L, label = "A")
        viewModel.startAdHocTimer(20_000L, label = "B")
        advanceUntilIdle()
        val ids = viewModel.uiState.value.activeTimers.map { it.timerId }
        nowMs += 25_000L
        for (id in ids) {
            viewModel.onForegroundTimerExpired(id)
        }
        advanceUntilIdle()
        assertEquals(2, viewModel.uiState.value.ringingTimers.size)

        viewModel.stopAllRingingTimers()
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.activeTimers.isEmpty())
        for (id in ids) {
            assertEquals(TimerStatus.DISMISSED, activeTimerDao.getById(id)?.status)
        }
        collector.cancel()
    }

    @Test
    fun refreshPermissionsTriggersNotificationSyncOnlyWhenFlippedToGranted() = runTest(testDispatcher) {
        val collector = launch { viewModel.uiState.collect {} }
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.permissionStatus.needsPostNotifications)
        assertTrue(viewModel.uiState.value.permissionStatus.needsFullScreenIntentSettings)
        assertEquals(0, permissionGrantedSyncCount)

        viewModel.refreshPermissions()
        advanceUntilIdle()
        assertEquals(0, permissionGrantedSyncCount)

        permissionChecker.status = WatchPermissionStatus(
            needsPostNotifications = false,
            needsFullScreenIntentSettings = false,
        )
        viewModel.refreshPermissions()
        advanceUntilIdle()
        assertFalse(viewModel.uiState.value.permissionStatus.needsPostNotifications)
        assertFalse(viewModel.uiState.value.permissionStatus.needsFullScreenIntentSettings)
        assertEquals(1, permissionGrantedSyncCount)

        viewModel.refreshPermissions()
        advanceUntilIdle()
        assertEquals(1, permissionGrantedSyncCount)
        collector.cancel()
    }

    private class FakeWatchPermissionChecker(
        var status: WatchPermissionStatus,
    ) : WatchPermissionChecker {
        override fun check(): WatchPermissionStatus = status
    }

    private object NoOpAlarmScheduler : TimerAlarmScheduler {
        override fun canScheduleExactAlarms(): Boolean = true
        override fun scheduleTimerAlarm(timerId: String, triggerAtEpochMs: Long): ExactAlarmScheduleResult =
            ExactAlarmScheduleResult.SCHEDULED_EXACT

        override fun cancelTimerAlarm(timerId: String) = Unit
    }

    private object NoOpRingingController : TimerRingingController {
        override fun startRinging(timer: ActiveTimerEntity, totalRingingCount: Int) = Unit
        override fun updateRinging(primaryTimer: ActiveTimerEntity, totalRingingCount: Int) = Unit
        override fun startRingingAfterRecovery(
            primaryTimer: ActiveTimerEntity,
            totalRingingCount: Int,
            isBootCompleted: Boolean,
        ) = Unit
        override fun stopRinging() = Unit
    }

    private object NoOpNotificationBridge : TimerNotificationBridge {
        override fun syncActiveTimerNotifications(activeTimers: List<ActiveTimerEntity>) = Unit
    }

    private class FakeActiveTimerDao : ActiveTimerDao {
        private val rows = MutableStateFlow<Map<String, ActiveTimerEntity>>(emptyMap())

        override fun observeActiveTimers(): Flow<List<ActiveTimerEntity>> =
            rows.map { sortActive(it.values) }

        override suspend fun getActiveTimers(): List<ActiveTimerEntity> =
            sortActive(rows.value.values)

        override fun observeActiveTimerById(timerId: String): Flow<ActiveTimerEntity?> =
            rows.map { map -> map[timerId]?.takeUnless { it.status.isTerminal } }

        override suspend fun getById(timerId: String): ActiveTimerEntity? = rows.value[timerId]

        override suspend fun getAllIncludingTombstones(): List<ActiveTimerEntity> =
            rows.value.values.toList()

        override fun observeNextExpiringTimer(): Flow<ActiveTimerEntity?> =
            rows.map { map ->
                map.values
                    .filter { it.status == TimerStatus.RUNNING && it.endTimeEpochMs != null }
                    .minByOrNull { requireNotNull(it.endTimeEpochMs) }
            }

        override suspend fun getNextExpiringTimer(): ActiveTimerEntity? =
            rows.value.values
                .filter { it.status == TimerStatus.RUNNING && it.endTimeEpochMs != null }
                .minByOrNull { requireNotNull(it.endTimeEpochMs) }

        override suspend fun upsert(timer: ActiveTimerEntity) {
            rows.value = rows.value + (timer.timerId to timer)
        }

        override suspend fun upsertAll(timers: List<ActiveTimerEntity>) {
            rows.value = rows.value + timers.associateBy { it.timerId }
        }

        override fun observeRecentTimers(limit: Int): Flow<List<ActiveTimerEntity>> =
            rows.map { map ->
                map.values
                    .filter { it.status.isTerminal && it.originalDurationMs > 0L }
                    .sortedWith(compareByDescending<ActiveTimerEntity> { it.updatedAtEpochMs }.thenByDescending { it.timerId })
                    .take(limit)
            }

        override suspend fun pruneExpiredTombstones(cutoffEpochMs: Long): Int = 0

        override suspend fun deleteById(timerId: String) {
            rows.value = rows.value - timerId
        }

        private fun sortActive(values: Collection<ActiveTimerEntity>): List<ActiveTimerEntity> =
            values
                .filterNot { it.status.isTerminal }
                .sortedWith(
                    compareBy<ActiveTimerEntity>(
                        {
                            when (it.status) {
                                TimerStatus.RINGING -> 0
                                TimerStatus.RUNNING -> 1
                                else -> 2
                            }
                        },
                        { it.endTimeEpochMs ?: Long.MAX_VALUE },
                        { -it.updatedAtEpochMs },
                    ),
                )
    }

    private class FakeTimerPresetDao : TimerPresetDao {
        private val rows = MutableStateFlow<Map<String, TimerPresetEntity>>(emptyMap())

        override fun observeAllPresets(): Flow<List<TimerPresetEntity>> =
            rows.map { sortPresets(it.values) }

        override fun observeFavoritePresets(): Flow<List<TimerPresetEntity>> =
            rows.map { sortPresets(it.values.filter { p -> p.isFavorite }) }

        override suspend fun getAllPresets(): List<TimerPresetEntity> =
            sortPresets(rows.value.values)

        override suspend fun getFavoritePresets(): List<TimerPresetEntity> =
            sortPresets(rows.value.values.filter { it.isFavorite })

        override suspend fun getById(presetId: String): TimerPresetEntity? = rows.value[presetId]

        override suspend fun upsert(preset: TimerPresetEntity) {
            rows.value = rows.value + (preset.presetId to preset)
        }

        override suspend fun upsertAll(presets: List<TimerPresetEntity>) {
            rows.value = rows.value + presets.associateBy { it.presetId }
        }

        override suspend fun deleteById(presetId: String) {
            rows.value = rows.value - presetId
        }

        override suspend fun deleteAll() {
            rows.value = emptyMap()
        }

        private fun sortPresets(values: Collection<TimerPresetEntity>): List<TimerPresetEntity> =
            values.sortedWith(
                compareBy<TimerPresetEntity>(
                    { !it.isFavorite },
                    { it.label.lowercase() },
                    { -it.updatedAtEpochMs },
                ),
            )
    }
}
