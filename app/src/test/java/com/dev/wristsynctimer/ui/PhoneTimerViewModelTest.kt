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
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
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

    private fun TestScope.startCollectingUiState() = backgroundScope.launch {
        viewModel.uiState.collect {}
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

        override suspend fun pruneExpiredTombstones(cutoffEpochMs: Long): Int {
            val remaining = state.value.filterValues {
                !(it.status.isTerminal && it.updatedAtEpochMs < cutoffEpochMs)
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
