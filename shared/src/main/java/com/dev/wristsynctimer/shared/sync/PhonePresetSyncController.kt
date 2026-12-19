package com.dev.wristsynctimer.shared.sync

import com.dev.wristsynctimer.shared.database.CustomSoundDao
import com.dev.wristsynctimer.shared.database.CustomSoundEntity
import com.dev.wristsynctimer.shared.database.TimerPresetDao
import com.dev.wristsynctimer.shared.database.TimerPresetEntity
import com.dev.wristsynctimer.shared.sound.SoundFileStore
import java.io.InputStream
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class PhoneLibrarySyncResult(
    val uploadedSoundIds: Set<String>,
    val skippedSoundIds: Set<String>,
    val deletedAssetIds: Set<String>,
    val presetSnapshotPublished: Boolean,
)

/**
 * Single-source-of-truth controller on `:app` (Phone) for presets and custom `.mp3` sounds.
 *
 * Publishes authoritative `/presets/snapshot` DataItems (`.setUrgent()`) and deduplicates
 * `/sound/asset/<soundId>` uploads by comparing SHA-256 digests.
 */
class PhonePresetSyncController(
    private val timerPresetDao: TimerPresetDao,
    private val customSoundDao: CustomSoundDao,
    private val soundFileStore: SoundFileStore,
    private val transport: SyncTransport,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val syncMutex = Mutex()

    fun observePresets(): Flow<List<TimerPresetEntity>> = timerPresetDao.observeAllPresets()

    fun observeCustomSounds(): Flow<List<CustomSoundEntity>> = customSoundDao.observeAllSounds()

    suspend fun upsertPreset(preset: TimerPresetEntity): TimerPresetEntity = syncMutex.withLock {
        timerPresetDao.upsert(preset)
        publishPresetSnapshotLocked()
        preset
    }

    suspend fun deletePreset(presetId: String) = syncMutex.withLock {
        timerPresetDao.deleteById(presetId)
        publishPresetSnapshotLocked()
    }

    suspend fun saveCustomSound(
        soundId: String,
        displayName: String,
        input: InputStream,
    ): CustomSoundEntity = syncMutex.withLock {
        val localFileName = soundFileStore.defaultFileName(soundId)
        val writeResult = soundFileStore.writeSound(localFileName, input)
        val entity = CustomSoundEntity(
            soundId = soundId,
            displayName = displayName,
            localFileName = localFileName,
            sha256 = writeResult.sha256,
            updatedAtEpochMs = clock(),
        )
        customSoundDao.upsert(entity)

        val publishedDigests = transport.getLocalPublishedSoundAssetDigests()
        if (!publishedDigests[soundId].equals(entity.sha256, ignoreCase = true)) {
            transport.putSoundAsset(
                soundId = entity.soundId,
                displayName = entity.displayName,
                localFileName = entity.localFileName,
                sha256 = entity.sha256,
                updatedAtEpochMs = entity.updatedAtEpochMs,
                file = writeResult.file,
            )
        }
        publishPresetSnapshotLocked()
        entity
    }

    suspend fun renameCustomSound(
        soundId: String,
        newDisplayName: String,
    ): CustomSoundEntity? = syncMutex.withLock {
        val existing = customSoundDao.getById(soundId) ?: return@withLock null
        val updated = existing.copy(
            displayName = newDisplayName,
            updatedAtEpochMs = clock(),
        )
        customSoundDao.upsert(updated)
        publishPresetSnapshotLocked()
        updated
    }

    suspend fun deleteCustomSound(soundId: String) = syncMutex.withLock {
        val existing = customSoundDao.getById(soundId)
        val fileName = existing?.localFileName
            ?: runCatching { soundFileStore.defaultFileName(soundId) }.getOrNull()
        customSoundDao.deleteById(soundId)
        if (fileName != null) {
            runCatching { soundFileStore.deleteSound(fileName) }
        }
        transport.deleteSoundAsset(soundId)
        publishPresetSnapshotLocked()
    }

    suspend fun syncAllToPeer(): PhoneLibrarySyncResult = syncMutex.withLock {
        val sounds = customSoundDao.getAllSounds()
        val publishedDigests = transport.getLocalPublishedSoundAssetDigests()
        val uploadedSoundIds = linkedSetOf<String>()
        val skippedSoundIds = linkedSetOf<String>()
        val deletedAssetIds = linkedSetOf<String>()

        for (sound in sounds) {
            val file = soundFileStore.resolveExistingFile(sound.localFileName) ?: continue
            if (publishedDigests[sound.soundId].equals(sound.sha256, ignoreCase = true)) {
                skippedSoundIds.add(sound.soundId)
            } else {
                val uploaded = transport.putSoundAsset(
                    soundId = sound.soundId,
                    displayName = sound.displayName,
                    localFileName = sound.localFileName,
                    sha256 = sound.sha256,
                    updatedAtEpochMs = sound.updatedAtEpochMs,
                    file = file,
                )
                if (uploaded) {
                    uploadedSoundIds.add(sound.soundId)
                }
            }
        }

        val activeSoundIds = sounds.mapTo(mutableSetOf()) { it.soundId }
        for (staleId in publishedDigests.keys - activeSoundIds) {
            if (transport.deleteSoundAsset(staleId)) {
                deletedAssetIds.add(staleId)
            }
        }

        val snapshotPublished = publishPresetSnapshotLocked()
        PhoneLibrarySyncResult(
            uploadedSoundIds = uploadedSoundIds,
            skippedSoundIds = skippedSoundIds,
            deletedAssetIds = deletedAssetIds,
            presetSnapshotPublished = snapshotPublished,
        )
    }

    private suspend fun publishPresetSnapshotLocked(): Boolean {
        val now = clock()
        val snapshot = PresetSnapshot(
            schemaVersion = SyncContracts.SNAPSHOT_SCHEMA_VERSION,
            generatedAtEpochMs = now,
            presets = timerPresetDao.getAllPresets().map { it.toSynced() },
            sounds = customSoundDao.getAllSounds().map { it.toSynced() },
        )
        return transport.putPresetSnapshot(
            payloadJson = SyncPayloadCodec.encodePresetSnapshot(snapshot),
            updatedAtEpochMs = now,
        )
    }
}
