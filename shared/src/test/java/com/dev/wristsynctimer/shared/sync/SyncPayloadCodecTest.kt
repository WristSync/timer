package com.dev.wristsynctimer.shared.sync

import com.dev.wristsynctimer.shared.database.ActiveTimerEntity
import com.dev.wristsynctimer.shared.database.CustomSoundEntity
import com.dev.wristsynctimer.shared.database.TimerPresetEntity
import com.dev.wristsynctimer.shared.model.DeviceOrigin
import com.dev.wristsynctimer.shared.model.TimerStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncPayloadCodecTest {
    private val now = 1_700_000_000_000L

    @Test
    fun syncContracts_constantsAndSoundAssetPaths() {
        assertEquals("wristsync_timer_node", SyncContracts.CAPABILITY_NODE)
        assertEquals("/timer/action", SyncContracts.PATH_TIMER_ACTION)
        assertEquals("/timer/state", SyncContracts.PATH_TIMER_STATE)
        assertEquals("/presets/snapshot", SyncContracts.PATH_PRESETS_SNAPSHOT)
        assertEquals("/sound/asset/", SyncContracts.PATH_SOUND_ASSET_PREFIX)

        val path = SyncContracts.soundAssetPath("sound-uuid-123")
        assertEquals("/sound/asset/sound-uuid-123", path)
        assertEquals("sound-uuid-123", SyncContracts.extractSoundIdFromAssetPath(path))

        assertNull(SyncContracts.extractSoundIdFromAssetPath("/other/prefix/abc"))
        assertNull(SyncContracts.extractSoundIdFromAssetPath("/sound/asset/"))
        assertNull(SyncContracts.extractSoundIdFromAssetPath("/sound/asset/   "))
        assertNull(SyncContracts.extractSoundIdFromAssetPath("/sound/asset/nested/id"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun syncContracts_soundAssetPathRejectsBlankId() {
        SyncContracts.soundAssetPath("  ")
    }

    @Test(expected = IllegalArgumentException::class)
    fun syncContracts_soundAssetPathRejectsSlash() {
        SyncContracts.soundAssetPath("dir/file")
    }

    @Test
    fun actionPayloads_roundTripJsonAndBytesWithDiscriminator() {
        val actions: List<Pair<TimerActionType, TimerActionPayload>> = listOf(
            TimerActionType.START to TimerActionPayload.Start(
                timerId = "t-start-preset",
                presetId = "p-1",
                label = "Laundry",
                originalDurationMs = 2_700_000L,
                endTimeEpochMs = now + 2_700_000L,
                soundId = "s-1",
                originDevice = DeviceOrigin.PHONE,
                sentAtEpochMs = now,
            ),
            TimerActionType.START to TimerActionPayload.Start(
                timerId = "t-start-adhoc",
                label = "Quick Timer",
                originalDurationMs = 180_000L,
                endTimeEpochMs = now + 180_000L,
                originDevice = DeviceOrigin.WEAR,
                sentAtEpochMs = now + 1L,
            ),
            TimerActionType.PAUSE to TimerActionPayload.Pause(
                timerId = "t-pause",
                remainingMs = 95_000L,
                originDevice = DeviceOrigin.WEAR,
                sentAtEpochMs = now + 2L,
            ),
            TimerActionType.RESUME to TimerActionPayload.Resume(
                timerId = "t-resume",
                remainingMs = 95_000L,
                endTimeEpochMs = now + 97_000L,
                originDevice = DeviceOrigin.PHONE,
                sentAtEpochMs = now + 3L,
            ),
            TimerActionType.RESTART to TimerActionPayload.Restart(
                timerId = "t-old",
                newTimerId = "t-new",
                presetId = "p-1",
                label = "Laundry",
                originalDurationMs = 2_700_000L,
                endTimeEpochMs = now + 2_700_000L,
                soundId = "s-1",
                previousTerminalStatus = TimerStatus.DISMISSED,
                originDevice = DeviceOrigin.WEAR,
                sentAtEpochMs = now + 4L,
            ),
            TimerActionType.DISMISS to TimerActionPayload.Dismiss(
                timerId = "t-dismiss",
                terminalStatus = TimerStatus.DISMISSED,
                originDevice = DeviceOrigin.PHONE,
                sentAtEpochMs = now + 5L,
            ),
            TimerActionType.DISMISS to TimerActionPayload.Dismiss(
                timerId = "t-cancel",
                terminalStatus = TimerStatus.CANCELLED,
                originDevice = DeviceOrigin.WEAR,
                sentAtEpochMs = now + 6L,
            ),
        )

        for ((expectedType, payload) in actions) {
            assertEquals(expectedType, payload.actionType)

            val encodedJson = SyncPayloadCodec.encodeActionToJson(payload)
            assertTrue(
                "Expected discriminator \"action\":\"${expectedType.name}\" in $encodedJson",
                encodedJson.contains("\"action\":\"${expectedType.name}\""),
            )
            val decodedFromJson = SyncPayloadCodec.decodeActionFromJson(encodedJson)
            assertEquals(payload, decodedFromJson)
            assertEquals(expectedType, decodedFromJson.actionType)

            val encodedBytes = SyncPayloadCodec.encodeAction(payload)
            val decodedFromBytes = SyncPayloadCodec.decodeAction(encodedBytes)
            assertEquals(payload, decodedFromBytes)
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun restartAction_rejectsSameTimerId() {
        TimerActionPayload.Restart(
            timerId = "same-id",
            newTimerId = "same-id",
            label = "Tea",
            originalDurationMs = 60_000L,
            endTimeEpochMs = now + 60_000L,
            originDevice = DeviceOrigin.PHONE,
            sentAtEpochMs = now,
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun restartAction_rejectsNonTerminalPreviousStatus() {
        TimerActionPayload.Restart(
            timerId = "old-id",
            newTimerId = "new-id",
            label = "Tea",
            originalDurationMs = 60_000L,
            endTimeEpochMs = now + 60_000L,
            previousTerminalStatus = TimerStatus.RUNNING,
            originDevice = DeviceOrigin.PHONE,
            sentAtEpochMs = now,
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun dismissAction_rejectsNonTerminalStatus() {
        TimerActionPayload.Dismiss(
            timerId = "t-1",
            terminalStatus = TimerStatus.PAUSED,
            originDevice = DeviceOrigin.WEAR,
            sentAtEpochMs = now,
        )
    }

    @Test
    fun activeTimerSnapshot_roundTripsAndMapsEntities() {
        val emptySnapshot = ActiveTimerSnapshot(
            sourceDevice = DeviceOrigin.PHONE,
            generatedAtEpochMs = now,
            timers = emptyList(),
        )
        assertEquals(
            emptySnapshot,
            SyncPayloadCodec.decodeActiveTimerSnapshot(
                SyncPayloadCodec.encodeActiveTimerSnapshot(emptySnapshot),
            ),
        )

        val entities = listOf(
            ActiveTimerEntity(
                timerId = "uuid-1",
                presetId = "preset-1",
                label = "Laundry",
                originalDurationMs = 2_700_000L,
                remainingMs = 1_500_000L,
                endTimeEpochMs = now + 1_500_000L,
                status = TimerStatus.RUNNING,
                soundId = "sound-1",
                originDevice = DeviceOrigin.PHONE,
                updatedAtEpochMs = now,
            ),
            ActiveTimerEntity(
                timerId = "uuid-2",
                presetId = null,
                label = "Laundry",
                originalDurationMs = 600_000L,
                remainingMs = 300_000L,
                endTimeEpochMs = null,
                status = TimerStatus.PAUSED,
                soundId = null,
                originDevice = DeviceOrigin.WEAR,
                updatedAtEpochMs = now + 1_000L,
            ),
            ActiveTimerEntity(
                timerId = "uuid-3",
                presetId = "preset-2",
                label = "Pasta",
                originalDurationMs = 480_000L,
                remainingMs = 0L,
                endTimeEpochMs = now - 5_000L,
                status = TimerStatus.RINGING,
                soundId = "sound-2",
                originDevice = DeviceOrigin.PHONE,
                updatedAtEpochMs = now + 2_000L,
            ),
            ActiveTimerEntity(
                timerId = "uuid-4",
                presetId = null,
                label = "Old",
                originalDurationMs = 60_000L,
                remainingMs = 0L,
                endTimeEpochMs = null,
                status = TimerStatus.DISMISSED,
                soundId = null,
                originDevice = DeviceOrigin.WEAR,
                updatedAtEpochMs = now + 3_000L,
            ),
            ActiveTimerEntity(
                timerId = "uuid-5",
                presetId = null,
                label = "Cancelled",
                originalDurationMs = 60_000L,
                remainingMs = 0L,
                endTimeEpochMs = null,
                status = TimerStatus.CANCELLED,
                soundId = null,
                originDevice = DeviceOrigin.PHONE,
                updatedAtEpochMs = now + 4_000L,
            ),
        )

        val snapshot = ActiveTimerSnapshot(
            sourceDevice = DeviceOrigin.PHONE,
            generatedAtEpochMs = now + 5_000L,
            timers = entities.map { it.toSynced() },
        )

        val decodedJson = SyncPayloadCodec.decodeActiveTimerSnapshot(
            SyncPayloadCodec.encodeActiveTimerSnapshot(snapshot),
        )
        assertEquals(snapshot, decodedJson)
        assertEquals(entities, decodedJson.timers.map { it.toEntity() })

        val decodedBytes = SyncPayloadCodec.decodeActiveTimerSnapshotBytes(
            SyncPayloadCodec.encodeActiveTimerSnapshotBytes(snapshot),
        )
        assertEquals(snapshot, decodedBytes)
    }

    @Test
    fun presetSnapshot_roundTripsAndMapsEntities() {
        val emptySnapshot = PresetSnapshot(
            generatedAtEpochMs = now,
            presets = emptyList(),
        )
        assertEquals(
            emptySnapshot,
            SyncPayloadCodec.decodePresetSnapshot(
                SyncPayloadCodec.encodePresetSnapshot(emptySnapshot),
            ),
        )

        val presetEntities = listOf(
            TimerPresetEntity(
                presetId = "p-1",
                label = "Laundry",
                durationMs = 2_700_000L,
                soundId = "s-1",
                isFavorite = true,
                updatedAtEpochMs = now,
            ),
            TimerPresetEntity(
                presetId = "p-2",
                label = "Laundry",
                durationMs = 3_600_000L,
                soundId = null,
                isFavorite = false,
                updatedAtEpochMs = now + 500L,
            ),
        )
        val soundEntities = listOf(
            CustomSoundEntity(
                soundId = "s-1",
                displayName = "Soft Chime",
                localFileName = "s-1.mp3",
                sha256 = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
                updatedAtEpochMs = now,
            ),
        )

        val snapshot = PresetSnapshot(
            generatedAtEpochMs = now + 1_000L,
            presets = presetEntities.map { it.toSynced() },
            sounds = soundEntities.map { it.toSynced() },
        )

        val decodedJson = SyncPayloadCodec.decodePresetSnapshot(
            SyncPayloadCodec.encodePresetSnapshot(snapshot),
        )
        assertEquals(snapshot, decodedJson)
        assertEquals(presetEntities, decodedJson.presets.map { it.toEntity() })
        assertEquals(soundEntities, decodedJson.sounds.map { it.toEntity() })

        val decodedBytes = SyncPayloadCodec.decodePresetSnapshotBytes(
            SyncPayloadCodec.encodePresetSnapshotBytes(snapshot),
        )
        assertEquals(snapshot, decodedBytes)
    }

    @Test
    fun codec_ignoresUnknownFieldsForForwardCompatibility() {
        val rawAction = """
            {
              "action": "PAUSE",
              "timerId": "timer-1",
              "remainingMs": 42000,
              "originDevice": "phone",
              "sentAtEpochMs": $now,
              "futureField": "ignored-value"
            }
        """.trimIndent()
        val decodedAction = SyncPayloadCodec.decodeActionFromJson(rawAction)
        assertEquals(
            TimerActionPayload.Pause(
                timerId = "timer-1",
                remainingMs = 42_000L,
                originDevice = DeviceOrigin.PHONE,
                sentAtEpochMs = now,
            ),
            decodedAction,
        )

        val rawSnapshot = """
            {
              "schemaVersion": 2,
              "sourceDevice": "wear",
              "generatedAtEpochMs": $now,
              "timers": [],
              "extraMeta": true
            }
        """.trimIndent()
        val decodedSnapshot = SyncPayloadCodec.decodeActiveTimerSnapshot(rawSnapshot)
        assertEquals(
            ActiveTimerSnapshot(
                schemaVersion = 2,
                sourceDevice = DeviceOrigin.WEAR,
                generatedAtEpochMs = now,
                timers = emptyList(),
            ),
            decodedSnapshot,
        )

        val rawPresets = """
            {
              "schemaVersion": 2,
              "generatedAtEpochMs": $now,
              "presets": [],
              "sounds": [],
              "futureFlag": 123
            }
        """.trimIndent()
        val decodedPresets = SyncPayloadCodec.decodePresetSnapshot(rawPresets)
        assertEquals(
            PresetSnapshot(
                schemaVersion = 2,
                generatedAtEpochMs = now,
                presets = emptyList(),
                sounds = emptyList(),
            ),
            decodedPresets,
        )
    }
}
