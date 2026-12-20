package com.dev.wristsynctimer.shared.sync

import com.dev.wristsynctimer.shared.database.CustomSoundDao
import com.dev.wristsynctimer.shared.database.CustomSoundEntity
import com.dev.wristsynctimer.shared.database.TimerPresetDao
import com.dev.wristsynctimer.shared.sound.SoundFileStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerializationException

enum class SoundAssetApplyResult {
    WRITTEN,
    SKIPPED_UNCHANGED,
    CHECKSUM_MISMATCH,
    FAILED,
}

data class PresetSnapshotApplyResult(
    val applied: Boolean,
    val presetCount: Int = 0,
    val soundCount: Int = 0,
    val deletedFileNames: Set<String> = emptySet(),
)

data class WearLibraryReconcileResult(
    val presetSnapshotApplied: Boolean,
    val writtenSoundIds: Set<String>,
    val skippedSoundIds: Set<String>,
    val deletedFileNames: Set<String>,
)

/**
 * Consumer on `:wear` (Watch) for phone-authored `/presets/snapshot` metadata and
 * `/sound/asset/<soundId>` `.mp3` assets.
 */
class WearPresetSyncReceiver(
    private val timerPresetDao: TimerPresetDao,
    private val customSoundDao: CustomSoundDao,
    private val soundFileStore: SoundFileStore,
    private val transport: SyncTransport,
    private val runInTransaction: suspend (suspend () -> Unit) -> Unit = { block -> block() },
    private val onPresetsUpdated: () -> Unit = {},
) {
    private val syncMutex = Mutex()
    private var lastAppliedSnapshotEpochMs: Long = Long.MIN_VALUE

    suspend fun onPresetSnapshotJsonReceived(rawJson: String): PresetSnapshotApplyResult {
        val snapshot = try {
            SyncPayloadCodec.decodePresetSnapshot(rawJson)
        } catch (_: SerializationException) {
            return PresetSnapshotApplyResult(applied = false)
        } catch (_: IllegalArgumentException) {
            return PresetSnapshotApplyResult(applied = false)
        }
        return onPresetSnapshotReceived(snapshot)
    }

    suspend fun onPresetSnapshotReceived(snapshot: PresetSnapshot): PresetSnapshotApplyResult {
        val result = syncMutex.withLock {
            applyPresetSnapshotLocked(snapshot)
        }
        if (result.applied) {
            onPresetsUpdated()
        }
        return result
    }

    suspend fun onSoundAssetChanged(incoming: IncomingSoundAsset): SoundAssetApplyResult =
        syncMutex.withLock {
            applySoundAssetLocked(incoming)
        }

    suspend fun onSoundAssetDeleted(soundId: String): Boolean = syncMutex.withLock {
        val existing = customSoundDao.getById(soundId)
        val fileName = existing?.localFileName
            ?: runCatching { soundFileStore.defaultFileName(soundId) }.getOrNull()
        val fileDeleted = fileName?.let {
            runCatching { soundFileStore.deleteSound(it) }.getOrDefault(false)
        } ?: false
        if (existing != null) {
            customSoundDao.deleteById(soundId)
        }
        fileDeleted || existing != null
    }

    suspend fun reconcilePresetsAndSoundsFromPeer(): WearLibraryReconcileResult {
        val result = syncMutex.withLock {
            val remoteSnapshots = transport.getRemotePresetSnapshots()
            val newestSnapshot = remoteSnapshots.mapNotNull { item ->
                try {
                    SyncPayloadCodec.decodePresetSnapshot(item.payloadJson)
                } catch (_: SerializationException) {
                    null
                } catch (_: IllegalArgumentException) {
                    null
                }
            }.maxByOrNull { it.generatedAtEpochMs }

            val deletedFileNames = linkedSetOf<String>()
            var presetSnapshotApplied = false
            if (newestSnapshot != null) {
                val applyResult = applyPresetSnapshotLocked(newestSnapshot)
                presetSnapshotApplied = applyResult.applied
                deletedFileNames.addAll(applyResult.deletedFileNames)
            }

            val retainedSoundIds = customSoundDao.getAllSounds().mapTo(mutableSetOf()) { it.soundId }
            val remoteAssets = transport.getRemoteSoundAssets()
            val writtenSoundIds = linkedSetOf<String>()
            val skippedSoundIds = linkedSetOf<String>()

            for (asset in remoteAssets) {
                if (newestSnapshot != null && asset.metadata.soundId !in retainedSoundIds) {
                    continue
                }
                when (applySoundAssetLocked(asset)) {
                    SoundAssetApplyResult.WRITTEN -> writtenSoundIds.add(asset.metadata.soundId)
                    SoundAssetApplyResult.SKIPPED_UNCHANGED ->
                        skippedSoundIds.add(asset.metadata.soundId)
                    SoundAssetApplyResult.CHECKSUM_MISMATCH,
                    SoundAssetApplyResult.FAILED,
                    -> Unit
                }
            }

            if (newestSnapshot != null) {
                val retainedFileNames = customSoundDao.getAllSounds()
                    .mapTo(mutableSetOf()) { it.localFileName }
                deletedFileNames.addAll(deleteOrphanedSoundFiles(retainedFileNames))
            }

            WearLibraryReconcileResult(
                presetSnapshotApplied = presetSnapshotApplied,
                writtenSoundIds = writtenSoundIds,
                skippedSoundIds = skippedSoundIds,
                deletedFileNames = deletedFileNames,
            )
        }
        if (result.presetSnapshotApplied) {
            onPresetsUpdated()
        }
        return result
    }

    private suspend fun applyPresetSnapshotLocked(
        snapshot: PresetSnapshot,
    ): PresetSnapshotApplyResult {
        if (snapshot.generatedAtEpochMs < lastAppliedSnapshotEpochMs) {
            return PresetSnapshotApplyResult(applied = false)
        }

        val incomingSounds = snapshot.sounds.map { it.toEntity() }
        val incomingSoundIds = incomingSounds.mapTo(mutableSetOf()) { it.soundId }
        val sanitizedPresets = snapshot.presets.map { preset ->
            preset.toEntity().copy(
                soundId = preset.soundId?.takeIf { it in incomingSoundIds },
            )
        }

        // Sync custom_sounds before timer_presets so foreign-key references remain valid.
        runInTransaction {
            customSoundDao.syncAll(incomingSounds)
            timerPresetDao.replaceAll(sanitizedPresets)
        }
        lastAppliedSnapshotEpochMs = snapshot.generatedAtEpochMs

        val retainedFileNames = incomingSounds.mapTo(mutableSetOf()) { it.localFileName }
        val deletedFileNames = deleteOrphanedSoundFiles(retainedFileNames)

        return PresetSnapshotApplyResult(
            applied = true,
            presetCount = sanitizedPresets.size,
            soundCount = incomingSounds.size,
            deletedFileNames = deletedFileNames,
        )
    }

    private suspend fun applySoundAssetLocked(
        incoming: IncomingSoundAsset,
    ): SoundAssetApplyResult {
        val meta = incoming.metadata
        val localFileName = try {
            val candidate = meta.localFileName.ifBlank {
                soundFileStore.defaultFileName(meta.soundId)
            }
            soundFileStore.fileFor(candidate)
            candidate
        } catch (_: Exception) {
            return SoundAssetApplyResult.FAILED
        }

        val existingFile = soundFileStore.resolveExistingFile(localFileName)
        if (existingFile != null && meta.sha256.isNotBlank()) {
            val existingSha256 = runCatching {
                soundFileStore.computeSha256(existingFile)
            }.getOrNull()
            if (existingSha256 != null && existingSha256.equals(meta.sha256, ignoreCase = true)) {
                val existingEntity = customSoundDao.getById(meta.soundId)
                val resolvedDisplayName = meta.displayName.ifBlank {
                    existingEntity?.displayName ?: meta.soundId
                }
                if (
                    existingEntity == null ||
                    existingEntity.displayName != resolvedDisplayName ||
                    existingEntity.localFileName != localFileName ||
                    !existingEntity.sha256.equals(existingSha256, ignoreCase = true) ||
                    existingEntity.updatedAtEpochMs != meta.updatedAtEpochMs
                ) {
                    customSoundDao.upsert(
                        CustomSoundEntity(
                            soundId = meta.soundId,
                            displayName = resolvedDisplayName,
                            localFileName = localFileName,
                            sha256 = existingSha256,
                            updatedAtEpochMs = meta.updatedAtEpochMs,
                        ),
                    )
                }
                return SoundAssetApplyResult.SKIPPED_UNCHANGED
            }
        }

        val reader = incoming.assetReader ?: return SoundAssetApplyResult.FAILED
        val writeResult = try {
            reader.read { input ->
                soundFileStore.writeSound(localFileName, input)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        } ?: return SoundAssetApplyResult.FAILED

        if (meta.sha256.isNotBlank() && !writeResult.sha256.equals(meta.sha256, ignoreCase = true)) {
            runCatching { soundFileStore.deleteSound(localFileName) }
            return SoundAssetApplyResult.CHECKSUM_MISMATCH
        }

        val existingEntity = customSoundDao.getById(meta.soundId)
        val resolvedDisplayName = meta.displayName.ifBlank {
            existingEntity?.displayName ?: meta.soundId
        }
        customSoundDao.upsert(
            CustomSoundEntity(
                soundId = meta.soundId,
                displayName = resolvedDisplayName,
                localFileName = localFileName,
                sha256 = writeResult.sha256,
                updatedAtEpochMs = meta.updatedAtEpochMs,
            ),
        )
        return SoundAssetApplyResult.WRITTEN
    }

    private fun deleteOrphanedSoundFiles(retainedFileNames: Set<String>): Set<String> {
        val deleted = linkedSetOf<String>()
        for (file in soundFileStore.listSoundFiles()) {
            if (file.name !in retainedFileNames && file.delete()) {
                deleted.add(file.name)
            }
        }
        return deleted
    }
}
