package com.dev.wristsynctimer.ui

import android.net.Uri
import com.dev.wristsynctimer.permissions.PhonePermissionChecker
import com.dev.wristsynctimer.permissions.PhonePermissionStatus
import com.dev.wristsynctimer.shared.database.ActiveTimerDao
import com.dev.wristsynctimer.shared.database.ActiveTimerEntity
import com.dev.wristsynctimer.shared.database.CustomSoundDao
import com.dev.wristsynctimer.shared.database.CustomSoundEntity
import com.dev.wristsynctimer.shared.database.TimerPresetDao
import com.dev.wristsynctimer.shared.database.TimerPresetEntity
import com.dev.wristsynctimer.shared.model.DeviceOrigin
import com.dev.wristsynctimer.shared.model.TimerStatus
import com.dev.wristsynctimer.shared.sound.SoundFileStore
import com.dev.wristsynctimer.shared.sync.IncomingSoundAsset
import com.dev.wristsynctimer.shared.sync.PhonePresetSyncController
import com.dev.wristsynctimer.shared.sync.RemotePresetSnapshotItem
import com.dev.wristsynctimer.shared.sync.RemoteTimerSnapshotItem
import com.dev.wristsynctimer.shared.sync.SyncTransport
import com.dev.wristsynctimer.shared.timer.ExactAlarmScheduleResult
import com.dev.wristsynctimer.shared.timer.LocalTimerController
import com.dev.wristsynctimer.shared.timer.TimerAlarmScheduler
import com.dev.wristsynctimer.shared.timer.TimerConflictResolver
import com.dev.wristsynctimer.shared.timer.TimerNotificationBridge
import com.dev.wristsynctimer.shared.timer.TimerRingingController
import com.dev.wristsynctimer.sound.PhoneSoundImporter
import com.dev.wristsynctimer.sound.SoundPreviewBackend
import com.dev.wristsynctimer.sound.SoundPreviewPlayer
import com.dev.wristsynctimer.ui.theme.ThemeMode
import com.dev.wristsynctimer.ui.theme.ThemePreferences
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PhoneTimerViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var tempDir: File
    private lateinit var activeTimerDao: FakeActiveTimerDao
    private lateinit var presetDao: FakeTimerPresetDao
    private lateinit var soundDao: FakeCustomSoundDao
    private lateinit var soundFileStore: SoundFileStore
    private lateinit var transport: FakeSyncTransport
    private lateinit var permissionChecker: FakePermissionChecker
    private lateinit var themePreferences: FakeThemePreferences
    private lateinit var previewBackend: FakeSoundPreviewBackend
    private lateinit var soundPreviewPlayer: SoundPreviewPlayer
    private lateinit var timerController: LocalTimerController
    private lateinit var presetSyncController: PhonePresetSyncController
    private lateinit var viewModel: PhoneTimerViewModel

    private var nowMs = 1_000_000L
    private var nextId = 1

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        tempDir = Files.createTempDirectory("phone_vm_test").toFile()
        activeTimerDao = FakeActiveTimerDao()
        presetDao = FakeTimerPresetDao()
        soundDao = FakeCustomSoundDao()
        soundFileStore = SoundFileStore(tempDir)
        transport = FakeSyncTransport()
        permissionChecker = FakePermissionChecker(
            PhonePermissionStatus(needsPostNotifications = true),
        )
        themePreferences = FakeThemePreferences()
        previewBackend = FakeSoundPreviewBackend()
        soundPreviewPlayer = SoundPreviewPlayer(
            soundFileStore = soundFileStore,
            backend = previewBackend,
        )
        timerController = LocalTimerController(
            activeTimerDao = activeTimerDao,
            deviceOrigin = DeviceOrigin.PHONE,
            alarmScheduler = NoOpAlarmScheduler,
            ringingController = NoOpRingingController,
            notificationBridge = NoOpNotificationBridge,
            conflictResolver = TimerConflictResolver { "id-${nextId++}" },
            clock = { nowMs },
        )
        presetSyncController = PhonePresetSyncController(
            timerPresetDao = presetDao,
            customSoundDao = soundDao,
            soundFileStore = soundFileStore,
            transport = transport,
            clock = { nowMs },
        )
        viewModel = PhoneTimerViewModel(
            timerController = timerController,
            presetSyncController = presetSyncController,
            soundImporter = FailingSoundImporter,
            permissionChecker = permissionChecker,
            themePreferences = themePreferences,
            soundPreviewPlayer = soundPreviewPlayer,
            ioDispatcher = testDispatcher,
            clock = { nowMs },
            uuidProvider = { "preset-${nextId++}" },
        )
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        tempDir.deleteRecursively()
    }

    @Test
    fun startDuplicateLabelsPauseResumeRestartAndDismiss() = runTest(testDispatcher) {
        val collector = startCollectingUiState()
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.isLoaded)

        viewModel.startAdHocTimer(label = "Laundry", durationMs = 60_000L, soundId = null)
        viewModel.startAdHocTimer(label = "Laundry", durationMs = 120_000L, soundId = null)
        advanceUntilIdle()

        val timers = viewModel.uiState.value.activeTimers
        assertEquals(2, timers.size)
        assertEquals(listOf("Laundry", "Laundry"), timers.map { it.label })
        val firstId = timers[0].timerId
        val secondId = timers[1].timerId
        assertNotEquals(firstId, secondId)

        nowMs += 15_000L
        viewModel.pauseTimer(firstId)
        advanceUntilIdle()
        assertEquals(TimerStatus.PAUSED, activeTimerDao.getById(firstId)?.status)

        viewModel.resumeTimer(firstId)
        advanceUntilIdle()
        assertEquals(TimerStatus.RUNNING, activeTimerDao.getById(firstId)?.status)

        viewModel.restartTimer(firstId)
        advanceUntilIdle()
        assertEquals(TimerStatus.CANCELLED, activeTimerDao.getById(firstId)?.status)
        val restarted = viewModel.uiState.value.activeTimers.first { it.timerId != secondId }
        assertNotEquals(firstId, restarted.timerId)
        assertEquals("Laundry", restarted.label)

        // Running timer dismiss records CANCELLED.
        viewModel.dismissTimer(restarted)
        advanceUntilIdle()
        assertEquals(TimerStatus.CANCELLED, activeTimerDao.getById(restarted.timerId)?.status)

        // Ringing timer dismiss records DISMISSED.
        timerController.onTimerExpired(secondId)
        nowMs = (activeTimerDao.getById(secondId)?.endTimeEpochMs ?: nowMs) + 1_000L
        timerController.onTimerExpired(secondId)
        advanceUntilIdle()
        val ringing = viewModel.uiState.value.ringingTimers.single()
        viewModel.dismissTimer(ringing)
        advanceUntilIdle()
        assertEquals(TimerStatus.DISMISSED, activeTimerDao.getById(secondId)?.status)
        assertTrue(viewModel.uiState.value.activeTimers.isEmpty())

        collector.cancel()
    }

    @Test
    fun presetCrudFavoriteToggleAndSyncSnapshotPublication() = runTest(testDispatcher) {
        val collector = startCollectingUiState()
        advanceUntilIdle()

        viewModel.savePreset(
            existingPresetId = null,
            label = "  Tea  ",
            durationMs = 180_000L,
            isFavorite = false,
            soundId = null,
        )
        advanceUntilIdle()

        val created = viewModel.uiState.value.presets.single()
        assertEquals("Tea", created.label)
        assertFalse(created.isFavorite)
        assertEquals(1, transport.publishedPresetSnapshots.size)

        viewModel.togglePresetFavorite(created)
        advanceUntilIdle()
        val favorited = viewModel.uiState.value.presets.single()
        assertTrue(favorited.isFavorite)
        assertEquals(created.presetId, favorited.presetId)
        assertEquals(2, transport.publishedPresetSnapshots.size)

        viewModel.savePreset(
            existingPresetId = favorited.presetId,
            label = "Green Tea",
            durationMs = 240_000L,
            isFavorite = true,
            soundId = null,
        )
        advanceUntilIdle()
        val edited = viewModel.uiState.value.presets.single()
        assertEquals(created.presetId, edited.presetId)
        assertEquals("Green Tea", edited.label)
        assertEquals(240_000L, edited.durationMs)
        assertEquals(3, transport.publishedPresetSnapshots.size)

        viewModel.deletePreset(edited.presetId)
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.presets.isEmpty())
        assertEquals(4, transport.publishedPresetSnapshots.size)

        collector.cancel()
    }

    @Test
    fun deleteCustomSoundBlocksWhenReferencedAndSucceedsWhenUnused() = runTest(testDispatcher) {
        val collector = startCollectingUiState()
        advanceUntilIdle()

        val sound = presetSyncController.saveCustomSound(
            soundId = "sound-1",
            displayName = "Chime",
            input = ByteArrayInputStream(byteArrayOf(1, 2, 3, 4)),
        )
        viewModel.savePreset(
            existingPresetId = null,
            label = "Stretch",
            durationMs = 60_000L,
            isFavorite = false,
            soundId = sound.soundId,
        )
        advanceUntilIdle()

        viewModel.deleteCustomSound(sound.soundId)
        advanceUntilIdle()
        assertNotNull(soundDao.getById(sound.soundId))
        assertNotNull(viewModel.uiState.value.userMessage)
        viewModel.consumeUserMessage()
        advanceUntilIdle()
        assertNull(viewModel.uiState.value.userMessage)

        val preset = viewModel.uiState.value.presets.single()
        viewModel.deletePreset(preset.presetId)
        advanceUntilIdle()

        viewModel.deleteCustomSound(sound.soundId)
        advanceUntilIdle()
        assertNull(soundDao.getById(sound.soundId))
        assertTrue(transport.deletedSoundIds.contains(sound.soundId))

        collector.cancel()
    }

    @Test
    fun refreshPermissionsUpdatesUiState() = runTest(testDispatcher) {
        val collector = startCollectingUiState()
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.permissionStatus.needsPostNotifications)

        permissionChecker.status = PhonePermissionStatus(needsFullScreenIntentSettings = true)
        viewModel.refreshPermissions()
        advanceUntilIdle()
        assertFalse(viewModel.uiState.value.permissionStatus.needsPostNotifications)
        assertTrue(viewModel.uiState.value.permissionStatus.needsFullScreenIntentSettings)

        collector.cancel()
    }

    @Test
    fun setThemeModeUpdatesUiStateAndPersistsToPreferences() = runTest(testDispatcher) {
        val collector = startCollectingUiState()
        advanceUntilIdle()
        assertEquals(ThemeMode.SYSTEM, viewModel.uiState.value.themeMode)

        viewModel.setThemeMode(ThemeMode.DARK)
        advanceUntilIdle()
        assertEquals(ThemeMode.DARK, themePreferences.themeMode.value)
        assertEquals(ThemeMode.DARK, viewModel.uiState.value.themeMode)

        viewModel.setThemeMode(ThemeMode.LIGHT)
        advanceUntilIdle()
        assertEquals(ThemeMode.LIGHT, themePreferences.themeMode.value)
        assertEquals(ThemeMode.LIGHT, viewModel.uiState.value.themeMode)

        collector.cancel()
    }

    @Test
    fun recentTimersTracksLastFiveCompletedTimersAndDropsOldestOnSixth() = runTest(testDispatcher) {
        val collector = startCollectingUiState()
        advanceUntilIdle()

        val createdIds = mutableListOf<String>()
        for (index in 1..6) {
            nowMs += 1_000L
            val started = timerController.startTimer(label = "Timer $index", durationMs = 60_000L)
            createdIds.add(started.timerId)
            nowMs += 1_000L
            val terminalStatus = if (index % 2 == 0) TimerStatus.DISMISSED else TimerStatus.CANCELLED
            timerController.dismissTimer(started.timerId, terminalStatus)
        }
        advanceUntilIdle()

        val recent = viewModel.uiState.value.recentTimers
        assertEquals(5, recent.size)
        assertEquals(
            createdIds.drop(1).reversed(),
            recent.map { it.timerId },
        )

        collector.cancel()
    }

    @Test
    fun restartRecentTimerStartsFreshUuidRunningTimerWithoutMutatingTombstone() =
        runTest(testDispatcher) {
            val collector = startCollectingUiState()
            advanceUntilIdle()

            val sound = presetSyncController.saveCustomSound(
                soundId = "sound-recent",
                displayName = "Chime",
                input = ByteArrayInputStream(byteArrayOf(5, 6, 7, 8)),
            )
            val preset = TimerPresetEntity(
                presetId = "preset-tea",
                label = "Tea",
                durationMs = 180_000L,
                soundId = sound.soundId,
                isFavorite = false,
                updatedAtEpochMs = nowMs,
            )
            presetSyncController.upsertPreset(preset)

            val started = timerController.startPreset(preset)
            nowMs += 5_000L
            timerController.dismissTimer(started.timerId, TimerStatus.DISMISSED)
            advanceUntilIdle()

            val recentTimer = viewModel.uiState.value.recentTimers.single()
            val originalUpdatedAt = recentTimer.updatedAtEpochMs

            nowMs += 10_000L
            viewModel.restartRecentTimer(recentTimer)
            advanceUntilIdle()

            val active = viewModel.uiState.value.activeTimers.single()
            assertNotEquals(recentTimer.timerId, active.timerId)
            assertEquals(TimerStatus.RUNNING, active.status)
            assertEquals("Tea", active.label)
            assertEquals(180_000L, active.originalDurationMs)
            assertEquals("preset-tea", active.presetId)
            assertEquals("sound-recent", active.soundId)

            val untouchedTombstone = activeTimerDao.getById(recentTimer.timerId)
            assertEquals(TimerStatus.DISMISSED, untouchedTombstone?.status)
            assertEquals(originalUpdatedAt, untouchedTombstone?.updatedAtEpochMs)

            collector.cancel()
        }

    @Test
    fun startAdHocTimerWithSaveAsPresetCreatesSyncedPresetAndLinksTimer() = runTest(testDispatcher) {
        val collector = startCollectingUiState()
        advanceUntilIdle()

        val sound = presetSyncController.saveCustomSound(
            soundId = "sound-adhoc",
            displayName = "Bell",
            input = ByteArrayInputStream(byteArrayOf(1, 3, 5, 7)),
        )
        advanceUntilIdle()
        val snapshotsBefore = transport.publishedPresetSnapshots.size

        viewModel.startAdHocTimer(
            label = "  Stretch  ",
            durationMs = 90_000L,
            soundId = sound.soundId,
            saveAsPreset = true,
        )
        advanceUntilIdle()

        val savedPreset = viewModel.uiState.value.presets.single()
        assertEquals("Stretch", savedPreset.label)
        assertEquals(90_000L, savedPreset.durationMs)
        assertEquals(sound.soundId, savedPreset.soundId)
        assertEquals(snapshotsBefore + 1, transport.publishedPresetSnapshots.size)

        val startedTimer = viewModel.uiState.value.activeTimers.single()
        assertEquals(savedPreset.presetId, startedTimer.presetId)
        assertEquals("Stretch", startedTimer.label)
        assertEquals(90_000L, startedTimer.originalDurationMs)
        assertEquals(sound.soundId, startedTimer.soundId)
        assertEquals("Saved \"Stretch\" as preset", viewModel.uiState.value.userMessage)

        collector.cancel()
    }

    @Test
    fun saveTimerAsPresetPromotesActiveAndRecentAdHocTimersAndPreventsDuplicatePromotion() =
        runTest(testDispatcher) {
            val collector = startCollectingUiState()
            advanceUntilIdle()

            // Active ad-hoc timer promotion + duplicate guard
            viewModel.startAdHocTimer(label = "Laundry", durationMs = 300_000L, soundId = null)
            advanceUntilIdle()
            val activeAdHoc = viewModel.uiState.value.activeTimers.single()
            assertTrue(viewModel.uiState.value.canSaveAsPreset(activeAdHoc))

            val snapshotsBefore = transport.publishedPresetSnapshots.size
            viewModel.saveTimerAsPreset(activeAdHoc)
            advanceUntilIdle()

            val firstPreset = viewModel.uiState.value.presets.single()
            assertEquals("Laundry", firstPreset.label)
            assertEquals(300_000L, firstPreset.durationMs)
            assertEquals(snapshotsBefore + 1, transport.publishedPresetSnapshots.size)
            assertEquals("Saved \"Laundry\" as preset", viewModel.uiState.value.userMessage)
            assertFalse(viewModel.uiState.value.canSaveAsPreset(activeAdHoc))

            // Duplicate call is a no-op while created preset exists.
            viewModel.saveTimerAsPreset(activeAdHoc)
            advanceUntilIdle()
            assertEquals(1, viewModel.uiState.value.presets.size)
            assertEquals(snapshotsBefore + 1, transport.publishedPresetSnapshots.size)

            // Deleting the preset re-enables saving that timer as a preset.
            viewModel.deletePreset(firstPreset.presetId)
            advanceUntilIdle()
            assertTrue(viewModel.uiState.value.canSaveAsPreset(activeAdHoc))

            // Preset-linked timer cannot be saved as a preset.
            val linkedPreset = TimerPresetEntity(
                presetId = "existing-preset",
                label = "Focus",
                durationMs = 600_000L,
                soundId = null,
                isFavorite = false,
                updatedAtEpochMs = nowMs,
            )
            presetSyncController.upsertPreset(linkedPreset)
            val linkedTimer = timerController.startPreset(linkedPreset)
            advanceUntilIdle()
            val snapshotsBeforeLinked = transport.publishedPresetSnapshots.size
            viewModel.saveTimerAsPreset(linkedTimer)
            advanceUntilIdle()
            assertEquals(snapshotsBeforeLinked, transport.publishedPresetSnapshots.size)

            // Recent ad-hoc timer referencing a deleted sound falls back cleanly to soundId = null.
            val sound = presetSyncController.saveCustomSound(
                soundId = "deleted-sound",
                displayName = "Old Bell",
                input = ByteArrayInputStream(byteArrayOf(9, 8, 7)),
            )
            val recentSource = timerController.startTimer(
                label = "Coffee",
                durationMs = 240_000L,
                presetId = null,
                soundId = sound.soundId,
            )
            nowMs += 5_000L
            timerController.dismissTimer(recentSource.timerId, TimerStatus.DISMISSED)
            presetSyncController.deleteCustomSound(sound.soundId)
            advanceUntilIdle()

            val recentAdHoc = viewModel.uiState.value.recentTimers.single()
            assertTrue(viewModel.uiState.value.canSaveAsPreset(recentAdHoc))
            viewModel.consumeUserMessage()
            val snapshotsBeforeRecent = transport.publishedPresetSnapshots.size
            viewModel.saveTimerAsPreset(recentAdHoc)
            advanceUntilIdle()

            val promotedRecent = viewModel.uiState.value.presets.single { it.label == "Coffee" }
            assertNull(promotedRecent.soundId)
            assertEquals(240_000L, promotedRecent.durationMs)
            assertEquals(snapshotsBeforeRecent + 1, transport.publishedPresetSnapshots.size)
            assertEquals("Saved \"Coffee\" as preset", viewModel.uiState.value.userMessage)
            assertFalse(viewModel.uiState.value.canSaveAsPreset(recentAdHoc))

            collector.cancel()
        }

    @Test
    fun soundPreviewUpdatesUiStateStopsOnDeleteAndReportsFailure() = runTest(testDispatcher) {
        val collector = startCollectingUiState()
        advanceUntilIdle()

        val sound = presetSyncController.saveCustomSound(
            soundId = "sound-preview",
            displayName = "Chime",
            input = ByteArrayInputStream(byteArrayOf(1, 2, 3, 4)),
        )
        advanceUntilIdle()

        viewModel.toggleSoundPreview(sound)
        advanceUntilIdle()
        assertEquals(sound.soundId, viewModel.uiState.value.previewingSoundId)

        // Deleting an unused previewed sound stops preview cleanly.
        viewModel.deleteCustomSound(sound.soundId)
        advanceUntilIdle()
        assertNull(viewModel.uiState.value.previewingSoundId)
        assertNull(soundDao.getById(sound.soundId))

        // Stopping manually clears active preview.
        val secondSound = presetSyncController.saveCustomSound(
            soundId = "sound-preview-2",
            displayName = "Bell",
            input = ByteArrayInputStream(byteArrayOf(5, 6, 7, 8)),
        )
        advanceUntilIdle()
        viewModel.toggleSoundPreview(secondSound)
        advanceUntilIdle()
        assertEquals(secondSound.soundId, viewModel.uiState.value.previewingSoundId)

        viewModel.stopSoundPreview()
        advanceUntilIdle()
        assertNull(viewModel.uiState.value.previewingSoundId)

        // Backend failure emits a user message.
        previewBackend.shouldStartSucceed = false
        viewModel.toggleSoundPreview(secondSound)
        advanceUntilIdle()
        assertNull(viewModel.uiState.value.previewingSoundId)
        assertEquals("Could not play \"Bell\"", viewModel.uiState.value.userMessage)

        collector.cancel()
    }

    private fun TestScope.startCollectingUiState() = backgroundScope.launch {
        viewModel.uiState.collect {}
    }

    private class FakeSoundPreviewBackend : SoundPreviewBackend {
        var shouldStartSucceed: Boolean = true

        override fun start(
            file: File,
            onCompletion: () -> Unit,
            onError: () -> Unit,
        ): Boolean = shouldStartSucceed

        override fun stopAndRelease() = Unit
    }

    private object NoOpAlarmScheduler : TimerAlarmScheduler {
        override fun canScheduleExactAlarms(): Boolean = true
        override fun scheduleTimerAlarm(timerId: String, triggerAtEpochMs: Long) =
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

    private object FailingSoundImporter : PhoneSoundImporter {
        override suspend fun importSound(uri: Uri): Result<CustomSoundEntity> =
            Result.failure(UnsupportedOperationException("Not exercised in JVM test"))
    }

    private class FakePermissionChecker(
        var status: PhonePermissionStatus,
    ) : PhonePermissionChecker {
        override fun check(): PhonePermissionStatus = status
    }

    private class FakeThemePreferences(
        initial: ThemeMode = ThemeMode.SYSTEM,
    ) : ThemePreferences {
        private val _themeMode = MutableStateFlow(initial)
        override val themeMode: StateFlow<ThemeMode> = _themeMode.asStateFlow()

        override fun setThemeMode(mode: ThemeMode) {
            _themeMode.value = mode
        }
    }

    private class FakeActiveTimerDao : ActiveTimerDao {
        private val state = MutableStateFlow<Map<String, ActiveTimerEntity>>(emptyMap())

        override fun observeActiveTimers(): Flow<List<ActiveTimerEntity>> =
            state.map { map -> map.values.filterNot { it.status.isTerminal } }

        override suspend fun getActiveTimers(): List<ActiveTimerEntity> =
            state.value.values.filterNot { it.status.isTerminal }

        override fun observeActiveTimerById(timerId: String): Flow<ActiveTimerEntity?> =
            state.map { map -> map[timerId]?.takeUnless { it.status.isTerminal } }

        override suspend fun getById(timerId: String): ActiveTimerEntity? = state.value[timerId]

        override suspend fun getAllIncludingTombstones(): List<ActiveTimerEntity> =
            state.value.values.toList()

        override fun observeNextExpiringTimer(): Flow<ActiveTimerEntity?> =
            state.map { map ->
                map.values
                    .filter { it.status == TimerStatus.RUNNING && it.endTimeEpochMs != null }
                    .minByOrNull { it.endTimeEpochMs ?: Long.MAX_VALUE }
            }

        override suspend fun getNextExpiringTimer(): ActiveTimerEntity? =
            state.value.values
                .filter { it.status == TimerStatus.RUNNING && it.endTimeEpochMs != null }
                .minByOrNull { it.endTimeEpochMs ?: Long.MAX_VALUE }

        override suspend fun upsert(timer: ActiveTimerEntity) {
            state.value = state.value + (timer.timerId to timer)
        }

        override suspend fun upsertAll(timers: List<ActiveTimerEntity>) {
            val next = state.value.toMutableMap()
            timers.forEach { next[it.timerId] = it }
            state.value = next
        }

        override fun observeRecentTimers(limit: Int): Flow<List<ActiveTimerEntity>> =
            state.map { map ->
                map.values
                    .filter { it.status.isTerminal && it.originalDurationMs > 0L }
                    .sortedWith(
                        compareByDescending<ActiveTimerEntity> { it.updatedAtEpochMs }
                            .thenByDescending { it.timerId },
                    )
                    .take(limit)
            }

        override suspend fun pruneExpiredTombstones(cutoffEpochMs: Long): Int {
            val retainedIds = state.value.values
                .filter { it.status.isTerminal && it.originalDurationMs > 0L }
                .sortedWith(
                    compareByDescending<ActiveTimerEntity> { it.updatedAtEpochMs }
                        .thenByDescending { it.timerId },
                )
                .take(ActiveTimerDao.DEFAULT_RECENT_TIMERS_LIMIT)
                .mapTo(mutableSetOf()) { it.timerId }
            val remaining = state.value.filterValues {
                !(it.status.isTerminal &&
                    it.updatedAtEpochMs < cutoffEpochMs &&
                    it.timerId !in retainedIds)
            }
            val removed = state.value.size - remaining.size
            state.value = remaining
            return removed
        }

        override suspend fun deleteById(timerId: String) {
            state.value = state.value - timerId
        }
    }

    private class FakeTimerPresetDao : TimerPresetDao {
        private val state = MutableStateFlow<Map<String, TimerPresetEntity>>(emptyMap())

        override fun observeAllPresets(): Flow<List<TimerPresetEntity>> =
            state.map { it.values.toList() }

        override fun observeFavoritePresets(): Flow<List<TimerPresetEntity>> =
            state.map { map -> map.values.filter { it.isFavorite } }

        override suspend fun getAllPresets(): List<TimerPresetEntity> = state.value.values.toList()

        override suspend fun getFavoritePresets(): List<TimerPresetEntity> =
            state.value.values.filter { it.isFavorite }

        override suspend fun getById(presetId: String): TimerPresetEntity? = state.value[presetId]

        override suspend fun upsert(preset: TimerPresetEntity) {
            state.value = state.value + (preset.presetId to preset)
        }

        override suspend fun upsertAll(presets: List<TimerPresetEntity>) {
            val next = state.value.toMutableMap()
            presets.forEach { next[it.presetId] = it }
            state.value = next
        }

        override suspend fun deleteById(presetId: String) {
            state.value = state.value - presetId
        }

        override suspend fun deleteAll() {
            state.value = emptyMap()
        }

        override suspend fun replaceAll(presets: List<TimerPresetEntity>) {
            state.value = presets.associateBy { it.presetId }
        }
    }

    private class FakeCustomSoundDao : CustomSoundDao {
        private val state = MutableStateFlow<Map<String, CustomSoundEntity>>(emptyMap())

        override fun observeAllSounds(): Flow<List<CustomSoundEntity>> =
            state.map { it.values.toList() }

        override suspend fun getAllSounds(): List<CustomSoundEntity> = state.value.values.toList()

        override suspend fun getById(soundId: String): CustomSoundEntity? = state.value[soundId]

        override suspend fun upsert(sound: CustomSoundEntity) {
            state.value = state.value + (sound.soundId to sound)
        }

        override suspend fun upsertAll(sounds: List<CustomSoundEntity>) {
            val next = state.value.toMutableMap()
            sounds.forEach { next[it.soundId] = it }
            state.value = next
        }

        override suspend fun deleteById(soundId: String) {
            state.value = state.value - soundId
        }

        override suspend fun deleteNotIn(retainedSoundIds: List<String>) {
            state.value = state.value.filterKeys { it in retainedSoundIds }
        }

        override suspend fun deleteAll() {
            state.value = emptyMap()
        }

        override suspend fun syncAll(sounds: List<CustomSoundEntity>) {
            state.value = sounds.associateBy { it.soundId }
        }
    }

    private class FakeSyncTransport : SyncTransport {
        val publishedPresetSnapshots = mutableListOf<String>()
        val deletedSoundIds = mutableListOf<String>()
        private val publishedDigests = mutableMapOf<String, String>()

        override suspend fun getLocalNodeId(): String = "phone"
        override suspend fun getReachablePeerNodeIds(): Set<String> = emptySet()
        override suspend fun sendTimerAction(payloadBytes: ByteArray): Int = 0
        override suspend fun putTimerStateSnapshot(payloadJson: String, updatedAtEpochMs: Long): Boolean = true
        override suspend fun getRemoteTimerStateSnapshots(): List<RemoteTimerSnapshotItem> = emptyList()
        override suspend fun putPresetSnapshot(payloadJson: String, updatedAtEpochMs: Long): Boolean {
            publishedPresetSnapshots.add(payloadJson)
            return true
        }
        override suspend fun getRemotePresetSnapshots(): List<RemotePresetSnapshotItem> = emptyList()
        override suspend fun putSoundAsset(
            soundId: String,
            displayName: String,
            localFileName: String,
            sha256: String,
            updatedAtEpochMs: Long,
            file: File,
        ): Boolean {
            publishedDigests[soundId] = sha256
            return true
        }
        override suspend fun deleteSoundAsset(soundId: String): Boolean {
            publishedDigests.remove(soundId)
            deletedSoundIds.add(soundId)
            return true
        }
        override suspend fun getLocalPublishedSoundAssetDigests(): Map<String, String> =
            publishedDigests.toMap()
        override suspend fun getRemoteSoundAssets(): List<IncomingSoundAsset> = emptyList()
    }
}
