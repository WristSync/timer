package com.dev.wristsynctimer.shared.sync

import com.dev.wristsynctimer.shared.database.CustomSoundDao
import com.dev.wristsynctimer.shared.database.CustomSoundEntity
import com.dev.wristsynctimer.shared.database.TimerPresetDao
import com.dev.wristsynctimer.shared.database.TimerPresetEntity
import com.dev.wristsynctimer.shared.sound.SoundFileStore
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PresetAndSoundSyncTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    /**
     * In-memory pair of DAOs enforcing the same `timer_presets.soundId -> custom_sounds.soundId`
     * foreign key (`ON DELETE SET NULL`) constraint as Room.
     */
    private class FakeLibraryDb {
        val sounds = LinkedHashMap<String, CustomSoundEntity>()
        val presets = LinkedHashMap<String, TimerPresetEntity>()
        private val soundsFlow = MutableStateFlow<List<CustomSoundEntity>>(emptyList())
        private val presetsFlow = MutableStateFlow<List<TimerPresetEntity>>(emptyList())

        val customSoundDao = object : CustomSoundDao {
            override fun observeAllSounds(): Flow<List<CustomSoundEntity>> = soundsFlow
            override suspend fun getAllSounds(): List<CustomSoundEntity> = sounds.values.toList()
            override suspend fun getById(soundId: String): CustomSoundEntity? = sounds[soundId]

            override suspend fun upsert(sound: CustomSoundEntity) {
                sounds[sound.soundId] = sound
                emit()
            }

            override suspend fun upsertAll(sounds: List<CustomSoundEntity>) {
                for (sound in sounds) {
                    this@FakeLibraryDb.sounds[sound.soundId] = sound
                }
                emit()
            }

            override suspend fun deleteById(soundId: String) {
                if (sounds.remove(soundId) != null) {
                    clearSoundReferences(setOf(soundId))
                    emit()
                }
            }

            override suspend fun deleteNotIn(retainedSoundIds: List<String>) {
                val retained = retainedSoundIds.toSet()
                val removed = sounds.keys.filter { it !in retained }.toSet()
                if (removed.isNotEmpty()) {
                    removed.forEach { sounds.remove(it) }
                    clearSoundReferences(removed)
                    emit()
                }
            }

            override suspend fun deleteAll() {
                if (sounds.isNotEmpty()) {
                    val removed = sounds.keys.toSet()
                    sounds.clear()
                    clearSoundReferences(removed)
                    emit()
                }
            }

            override suspend fun syncAll(sounds: List<CustomSoundEntity>) {
                if (sounds.isEmpty()) {
                    deleteAll()
                } else {
                    upsertAll(sounds)
                    deleteNotIn(sounds.map { it.soundId })
                }
            }
        }

        val timerPresetDao = object : TimerPresetDao {
            override fun observeAllPresets(): Flow<List<TimerPresetEntity>> = presetsFlow
            override fun observeFavoritePresets(): Flow<List<TimerPresetEntity>> = presetsFlow
            override suspend fun getAllPresets(): List<TimerPresetEntity> = presets.values.toList()
            override suspend fun getFavoritePresets(): List<TimerPresetEntity> =
                presets.values.filter { it.isFavorite }

            override suspend fun getById(presetId: String): TimerPresetEntity? = presets[presetId]

            override suspend fun upsert(preset: TimerPresetEntity) {
                val soundId = preset.soundId
                check(soundId == null || soundId in sounds) {
                    "FK violation: missing custom sound '$soundId' for preset '${preset.presetId}'"
                }
                presets[preset.presetId] = preset
                emit()
            }

            override suspend fun upsertAll(presets: List<TimerPresetEntity>) {
                for (preset in presets) {
                    upsert(preset)
                }
            }

            override suspend fun deleteById(presetId: String) {
                if (presets.remove(presetId) != null) emit()
            }

            override suspend fun deleteAll() {
                if (presets.isNotEmpty()) {
                    presets.clear()
                    emit()
                }
            }

            override suspend fun replaceAll(presets: List<TimerPresetEntity>) {
                deleteAll()
                if (presets.isNotEmpty()) {
                    upsertAll(presets)
                }
            }
        }

        private fun clearSoundReferences(removedSoundIds: Set<String>) {
            for ((presetId, preset) in presets.entries.toList()) {
                if (preset.soundId in removedSoundIds) {
                    presets[presetId] = preset.copy(soundId = null)
                }
            }
        }

        private fun emit() {
            soundsFlow.value = sounds.values.toList()
            presetsFlow.value = presets.values.toList()
        }
    }

    private class FakeLibraryTransport(
        private val localNodeId: String,
    ) : SyncTransport {
        val publishedAssets = LinkedHashMap<String, Pair<RemoteSoundAssetMetadata, ByteArray>>()
        val publishedPresetSnapshots = mutableListOf<Pair<String, Long>>()
        val putSoundAssetCalls = mutableListOf<String>()
        val deleteSoundAssetCalls = mutableListOf<String>()
        var assetReadCalls: Int = 0

        override suspend fun getLocalNodeId(): String = localNodeId
        override suspend fun getReachablePeerNodeIds(): Set<String> = setOf("peer-node")
        override suspend fun sendTimerAction(payloadBytes: ByteArray): Int = 0
        override suspend fun putTimerStateSnapshot(payloadJson: String, updatedAtEpochMs: Long): Boolean =
            true

        override suspend fun getRemoteTimerStateSnapshots(): List<RemoteTimerSnapshotItem> = emptyList()

        override suspend fun putPresetSnapshot(
            payloadJson: String,
            updatedAtEpochMs: Long,
        ): Boolean {
            publishedPresetSnapshots.add(payloadJson to updatedAtEpochMs)
            return true
        }

        override suspend fun getRemotePresetSnapshots(): List<RemotePresetSnapshotItem> =
            publishedPresetSnapshots.lastOrNull()?.let { (json, updatedAt) ->
                listOf(RemotePresetSnapshotItem("phone-node", json, updatedAt))
            } ?: emptyList()

        override suspend fun putSoundAsset(
            soundId: String,
            displayName: String,
            localFileName: String,
            sha256: String,
            updatedAtEpochMs: Long,
            file: File,
        ): Boolean {
            putSoundAssetCalls.add(soundId)
            val bytes = file.readBytes()
            val metadata = RemoteSoundAssetMetadata(
                sourceNodeId = localNodeId,
                soundId = soundId,
                displayName = displayName,
                localFileName = localFileName,
                sha256 = sha256,
                updatedAtEpochMs = updatedAtEpochMs,
                hasAsset = true,
            )
            publishedAssets[soundId] = metadata to bytes
            return true
        }

        override suspend fun deleteSoundAsset(soundId: String): Boolean {
            deleteSoundAssetCalls.add(soundId)
            publishedAssets.remove(soundId)
            return true
        }

        override suspend fun getLocalPublishedSoundAssetDigests(): Map<String, String> =
            publishedAssets.mapValues { (_, pair) -> pair.first.sha256 }

        override suspend fun getRemoteSoundAssets(): List<IncomingSoundAsset> =
            publishedAssets.values.map { (meta, bytes) ->
                makeIncoming(meta, bytes)
            }

        fun makeIncoming(
            metadata: RemoteSoundAssetMetadata,
            bytes: ByteArray,
        ): IncomingSoundAsset = IncomingSoundAsset(
            metadata = metadata,
            assetReader = object : SoundAssetReader {
                override suspend fun <T> read(block: (InputStream) -> T): T {
                    assetReadCalls += 1
                    return ByteArrayInputStream(bytes).use(block)
                }
            },
        )
    }

    @Test
    fun phonePublishesSnapshotsAndDeduplicatesSoundUploadsBySha256() = runBlocking {
        var now = 1_000L
        val phoneDb = FakeLibraryDb()
        val phoneStore = SoundFileStore(tempFolder.newFolder("phone-sounds"))
        val transport = FakeLibraryTransport("phone-node")
        val phone = PhonePresetSyncController(
            timerPresetDao = phoneDb.timerPresetDao,
            customSoundDao = phoneDb.customSoundDao,
            soundFileStore = phoneStore,
            transport = transport,
            clock = { now++ },
        )

        val mp3V1 = "fake-mp3-audio-v1".encodeToByteArray()
        val savedSound = phone.saveCustomSound("s1", "Chime", ByteArrayInputStream(mp3V1))
        assertEquals(listOf("s1"), transport.putSoundAssetCalls)
        assertEquals(1, transport.publishedPresetSnapshots.size)

        // Upsert preset & delete preset both publish snapshot
        phone.upsertPreset(
            TimerPresetEntity("p1", "Tea", 180_000L, soundId = "s1", isFavorite = true, updatedAtEpochMs = now),
        )
        assertEquals(2, transport.publishedPresetSnapshots.size)

        // Rename sound publishes snapshot WITHOUT re-uploading .mp3 asset
        phone.renameCustomSound("s1", "Warm Chime")
        assertEquals(listOf("s1"), transport.putSoundAssetCalls)
        assertEquals(3, transport.publishedPresetSnapshots.size)

        // syncAllToPeer skips unchanged asset
        val syncResult1 = phone.syncAllToPeer()
        assertTrue(syncResult1.uploadedSoundIds.isEmpty())
        assertEquals(setOf("s1"), syncResult1.skippedSoundIds)
        assertEquals(listOf("s1"), transport.putSoundAssetCalls)

        // Updating bytes with a different SHA-256 re-uploads asset
        val mp3V2 = "fake-mp3-audio-v2-different".encodeToByteArray()
        val updatedSound = phone.saveCustomSound("s1", "Warm Chime", ByteArrayInputStream(mp3V2))
        assertTrue(savedSound.sha256 != updatedSound.sha256)
        assertEquals(listOf("s1", "s1"), transport.putSoundAssetCalls)

        // Deleting preset publishes snapshot
        phone.deletePreset("p1")
        val latest = SyncPayloadCodec.decodePresetSnapshot(transport.publishedPresetSnapshots.last().first)
        assertTrue(latest.presets.isEmpty())
        assertEquals(1, latest.sounds.size)
    }

    @Test
    fun watchDeduplicatesAssetReadsWritesAtomicallyAndRejectsChecksumMismatch() = runBlocking {
        val watchDb = FakeLibraryDb()
        val watchStore = SoundFileStore(tempFolder.newFolder("watch-sounds"))
        val transport = FakeLibraryTransport("watch-node")
        val watch = WearPresetSyncReceiver(
            timerPresetDao = watchDb.timerPresetDao,
            customSoundDao = watchDb.customSoundDao,
            soundFileStore = watchStore,
            transport = transport,
        )

        val phoneStore = SoundFileStore(tempFolder.newFolder("src-sounds"))
        val mp3V1 = "sound-bytes-v1".encodeToByteArray()
        val writtenV1 = phoneStore.writeSound("s1.mp3", ByteArrayInputStream(mp3V1))
        val metaV1 = RemoteSoundAssetMetadata(
            sourceNodeId = "phone-node",
            soundId = "s1",
            displayName = "Bell",
            localFileName = "s1.mp3",
            sha256 = writtenV1.sha256,
            updatedAtEpochMs = 100L,
            hasAsset = true,
        )

        // First transfer writes atomically with no .tmp file left behind
        val first = watch.onSoundAssetChanged(transport.makeIncoming(metaV1, mp3V1))
        assertEquals(SoundAssetApplyResult.WRITTEN, first)
        assertEquals(1, transport.assetReadCalls)
        assertNotNull(watchStore.resolveExistingFile("s1.mp3"))
        assertTrue(watchStore.ensureDirectory().listFiles()!!.none { it.name.endsWith(".tmp") })
        assertEquals("Bell", watchDb.customSoundDao.getById("s1")?.displayName)

        // Same SHA-256 skips assetReader.read completely, still updates renamed metadata
        val renamedMeta = metaV1.copy(displayName = "Soft Bell", updatedAtEpochMs = 150L)
        val duplicate = watch.onSoundAssetChanged(transport.makeIncoming(renamedMeta, mp3V1))
        assertEquals(SoundAssetApplyResult.SKIPPED_UNCHANGED, duplicate)
        assertEquals(1, transport.assetReadCalls)
        assertEquals("Soft Bell", watchDb.customSoundDao.getById("s1")?.displayName)

        // Corrupted payload with mismatched SHA-256 is rejected and removed
        val corruptMeta = metaV1.copy(soundId = "s-bad", localFileName = "s-bad.mp3", sha256 = "0".repeat(64))
        val bad = watch.onSoundAssetChanged(transport.makeIncoming(corruptMeta, mp3V1))
        assertEquals(SoundAssetApplyResult.CHECKSUM_MISMATCH, bad)
        assertNull(watchStore.resolveExistingFile("s-bad.mp3"))
        assertNull(watchDb.customSoundDao.getById("s-bad"))
    }

    @Test
    fun watchAppliesSnapshotFkSafelyIgnoresStaleSnapshotsAndCleansDeletedSounds() = runBlocking {
        var now = 5_000L
        val phoneDb = FakeLibraryDb()
        val watchDb = FakeLibraryDb()
        val phoneStore = SoundFileStore(tempFolder.newFolder("phone-del-sounds"))
        val watchStore = SoundFileStore(tempFolder.newFolder("watch-del-sounds"))
        val sharedTransport = FakeLibraryTransport("phone-node")

        val phone = PhonePresetSyncController(
            timerPresetDao = phoneDb.timerPresetDao,
            customSoundDao = phoneDb.customSoundDao,
            soundFileStore = phoneStore,
            transport = sharedTransport,
            clock = { now++ },
        )
        val watch = WearPresetSyncReceiver(
            timerPresetDao = watchDb.timerPresetDao,
            customSoundDao = watchDb.customSoundDao,
            soundFileStore = watchStore,
            transport = sharedTransport,
        )

        val mp3Bytes = "custom-chime-mp3".encodeToByteArray()
        val sound = phone.saveCustomSound("s-del", "Chime", ByteArrayInputStream(mp3Bytes))
        phone.upsertPreset(
            TimerPresetEntity("p-del", "Bread", 300_000L, soundId = "s-del", isFavorite = true, updatedAtEpochMs = now),
        )

        // Watch reconciles snapshot (custom_sounds synced before timer_presets -> FK safe) + asset
        val initialReconcile = watch.reconcilePresetsAndSoundsFromPeer()
        assertTrue(initialReconcile.presetSnapshotApplied)
        assertEquals(setOf("s-del"), initialReconcile.writtenSoundIds)
        assertEquals("s-del", watchDb.timerPresetDao.getById("p-del")?.soundId)
        assertNotNull(watchStore.resolveExistingFile("s-del.mp3"))

        // Older snapshot is ignored
        val staleResult = watch.onPresetSnapshotReceived(
            PresetSnapshot(
                generatedAtEpochMs = 1L,
                presets = emptyList(),
                sounds = emptyList(),
            ),
        )
        assertFalse(staleResult.applied)
        assertEquals(1, watchDb.timerPresetDao.getAllPresets().size)

        // Save stale copy of asset to simulate a DataItem delete that hasn't propagated yet
        val staleAssetMeta = RemoteSoundAssetMetadata(
            sourceNodeId = "phone-node",
            soundId = "s-del",
            displayName = "Chime",
            localFileName = sound.localFileName,
            sha256 = sound.sha256,
            updatedAtEpochMs = sound.updatedAtEpochMs,
            hasAsset = true,
        )

        // Phone deletes custom sound
        phone.deleteCustomSound("s-del")
        assertNull(phoneStore.resolveExistingFile("s-del.mp3"))
        assertNull(phoneDb.timerPresetDao.getById("p-del")?.soundId)
        assertEquals(listOf("s-del"), sharedTransport.deleteSoundAssetCalls)

        // Re-inject stale asset before watch reconciles to confirm snapshot prevents resurrection
        sharedTransport.publishedAssets["s-del"] = staleAssetMeta to mp3Bytes
        val afterDeleteReconcile = watch.reconcilePresetsAndSoundsFromPeer()
        assertTrue(afterDeleteReconcile.presetSnapshotApplied)
        assertTrue(afterDeleteReconcile.writtenSoundIds.isEmpty())
        assertTrue("s-del.mp3" in afterDeleteReconcile.deletedFileNames)
        assertNull(watchStore.resolveExistingFile("s-del.mp3"))
        assertNull(watchDb.customSoundDao.getById("s-del"))
        assertNull(watchDb.timerPresetDao.getById("p-del")?.soundId)

        // Direct onSoundAssetDeleted also removes file & DB entry
        val otherBytes = "other-sound".encodeToByteArray()
        val otherWritten = phoneStore.writeSound("s-direct.mp3", ByteArrayInputStream(otherBytes))
        watch.onSoundAssetChanged(
            sharedTransport.makeIncoming(
                RemoteSoundAssetMetadata(
                    sourceNodeId = "phone-node",
                    soundId = "s-direct",
                    displayName = "Other",
                    localFileName = "s-direct.mp3",
                    sha256 = otherWritten.sha256,
                    updatedAtEpochMs = now,
                    hasAsset = true,
                ),
                otherBytes,
            ),
        )
        assertNotNull(watchStore.resolveExistingFile("s-direct.mp3"))
        assertTrue(watch.onSoundAssetDeleted("s-direct"))
        assertNull(watchStore.resolveExistingFile("s-direct.mp3"))
        assertNull(watchDb.customSoundDao.getById("s-direct"))
    }

    @Test
    fun onPresetsUpdatedCallbackFiresOnlyWhenSnapshotApplied() = runBlocking {
        var now = 1_000L
        var callbackCount = 0
        val phoneDb = FakeLibraryDb()
        val watchDb = FakeLibraryDb()
        val phoneStore = SoundFileStore(tempFolder.newFolder("phone-cb-sounds"))
        val watchStore = SoundFileStore(tempFolder.newFolder("watch-cb-sounds"))
        val sharedTransport = FakeLibraryTransport("phone-node")

        val phone = PhonePresetSyncController(
            timerPresetDao = phoneDb.timerPresetDao,
            customSoundDao = phoneDb.customSoundDao,
            soundFileStore = phoneStore,
            transport = sharedTransport,
            clock = { now++ },
        )
        val watch = WearPresetSyncReceiver(
            timerPresetDao = watchDb.timerPresetDao,
            customSoundDao = watchDb.customSoundDao,
            soundFileStore = watchStore,
            transport = sharedTransport,
            onPresetsUpdated = { callbackCount++ },
        )

        val malformed = watch.onPresetSnapshotJsonReceived("{not valid json")
        assertFalse(malformed.applied)
        assertEquals(0, callbackCount)

        val applied = watch.onPresetSnapshotReceived(
            PresetSnapshot(
                generatedAtEpochMs = 2_000L,
                presets = listOf(
                    SyncedTimerPreset("p1", "Tea", 180_000L, soundId = null, isFavorite = true, updatedAtEpochMs = 2_000L),
                ),
                sounds = emptyList(),
            ),
        )
        assertTrue(applied.applied)
        assertEquals(1, callbackCount)

        val stale = watch.onPresetSnapshotReceived(
            PresetSnapshot(
                generatedAtEpochMs = 1_500L,
                presets = emptyList(),
                sounds = emptyList(),
            ),
        )
        assertFalse(stale.applied)
        assertEquals(1, callbackCount)

        now = 3_000L
        phone.upsertPreset(
            TimerPresetEntity("p2", "Pasta", 480_000L, soundId = null, isFavorite = false, updatedAtEpochMs = now),
        )
        val reconciled = watch.reconcilePresetsAndSoundsFromPeer()
        assertTrue(reconciled.presetSnapshotApplied)
        assertEquals(2, callbackCount)
    }
}
