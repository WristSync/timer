package com.dev.wristsynctimer.shared.sync

import kotlinx.serialization.json.Json

/**
 * JSON and UTF-8 byte serialization helpers for Wear OS Data Layer messages and snapshots.
 */
object SyncPayloadCodec {
    internal val json: Json = Json {
        classDiscriminator = "action"
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

    fun encodeActionToJson(payload: TimerActionPayload): String =
        json.encodeToString(TimerActionPayload.serializer(), payload)

    fun decodeActionFromJson(rawJson: String): TimerActionPayload =
        json.decodeFromString(TimerActionPayload.serializer(), rawJson)

    fun encodeAction(payload: TimerActionPayload): ByteArray =
        encodeActionToJson(payload).encodeToByteArray()

    fun decodeAction(bytes: ByteArray): TimerActionPayload =
        decodeActionFromJson(bytes.decodeToString())

    fun encodeActiveTimerSnapshot(snapshot: ActiveTimerSnapshot): String =
        json.encodeToString(ActiveTimerSnapshot.serializer(), snapshot)

    fun decodeActiveTimerSnapshot(rawJson: String): ActiveTimerSnapshot =
        json.decodeFromString(ActiveTimerSnapshot.serializer(), rawJson)

    fun encodeActiveTimerSnapshotBytes(snapshot: ActiveTimerSnapshot): ByteArray =
        encodeActiveTimerSnapshot(snapshot).encodeToByteArray()

    fun decodeActiveTimerSnapshotBytes(bytes: ByteArray): ActiveTimerSnapshot =
        decodeActiveTimerSnapshot(bytes.decodeToString())

    fun encodePresetSnapshot(snapshot: PresetSnapshot): String =
        json.encodeToString(PresetSnapshot.serializer(), snapshot)

    fun decodePresetSnapshot(rawJson: String): PresetSnapshot =
        json.decodeFromString(PresetSnapshot.serializer(), rawJson)

    fun encodePresetSnapshotBytes(snapshot: PresetSnapshot): ByteArray =
        encodePresetSnapshot(snapshot).encodeToByteArray()

    fun decodePresetSnapshotBytes(bytes: ByteArray): PresetSnapshot =
        decodePresetSnapshot(bytes.decodeToString())
}
