package com.dev.wristsynctimer.shared.sync

import com.dev.wristsynctimer.shared.database.ActiveTimerEntity
import com.dev.wristsynctimer.shared.database.CustomSoundEntity
import com.dev.wristsynctimer.shared.database.TimerPresetEntity
import com.dev.wristsynctimer.shared.model.TimerStatus
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Low-latency `MessageClient` action kinds sent over [SyncContracts.PATH_TIMER_ACTION].
 */
@Serializable
enum class TimerActionType {
    START,
    PAUSE,
    RESUME,
    RESTART,
    DISMISS,
}

/**
 * Polymorphic payload for fast timer actions over `MessageClient`.
 *
 * Uses `"action"` as the JSON class discriminator (configured in [SyncPayloadCodec]), so subtypes
 * intentionally avoid naming any property `action`.
 */
@Serializable
sealed interface TimerActionPayload {
    val timerId: String
    val originDevice: String
    val sentAtEpochMs: Long
    val actionType: TimerActionType

    @Serializable
    @SerialName("START")
    data class Start(
        override val timerId: String,
        val presetId: String? = null,
        val label: String,
        val originalDurationMs: Long,
        val endTimeEpochMs: Long,
        val soundId: String? = null,
        override val originDevice: String,
        override val sentAtEpochMs: Long,
    ) : TimerActionPayload {
        override val actionType: TimerActionType
            get() = TimerActionType.START
    }

    @Serializable
    @SerialName("PAUSE")
    data class Pause(
        override val timerId: String,
        val remainingMs: Long,
        override val originDevice: String,
        override val sentAtEpochMs: Long,
    ) : TimerActionPayload {
        override val actionType: TimerActionType
            get() = TimerActionType.PAUSE
    }

    @Serializable
    @SerialName("RESUME")
    data class Resume(
        override val timerId: String,
        val remainingMs: Long,
        val endTimeEpochMs: Long,
        override val originDevice: String,
        override val sentAtEpochMs: Long,
    ) : TimerActionPayload {
        override val actionType: TimerActionType
            get() = TimerActionType.RESUME
    }

    @Serializable
    @SerialName("RESTART")
    data class Restart(
        override val timerId: String,
        val newTimerId: String,
        val presetId: String? = null,
        val label: String,
        val originalDurationMs: Long,
        val endTimeEpochMs: Long,
        val soundId: String? = null,
        val previousTerminalStatus: TimerStatus = TimerStatus.CANCELLED,
        override val originDevice: String,
        override val sentAtEpochMs: Long,
    ) : TimerActionPayload {
        init {
            require(timerId != newTimerId) {
                "RESTART action must supply a fresh newTimerId distinct from timerId"
            }
            require(previousTerminalStatus.isTerminal) {
                "previousTerminalStatus must be terminal (DISMISSED or CANCELLED), got $previousTerminalStatus"
            }
        }

        override val actionType: TimerActionType
            get() = TimerActionType.RESTART
    }

    @Serializable
    @SerialName("DISMISS")
    data class Dismiss(
        override val timerId: String,
        val terminalStatus: TimerStatus = TimerStatus.DISMISSED,
        override val originDevice: String,
        override val sentAtEpochMs: Long,
    ) : TimerActionPayload {
        init {
            require(terminalStatus.isTerminal) {
                "terminalStatus must be terminal (DISMISSED or CANCELLED), got $terminalStatus"
            }
        }

        override val actionType: TimerActionType
            get() = TimerActionType.DISMISS
    }
}

@Serializable
data class SyncedActiveTimer(
    val timerId: String,
    val presetId: String? = null,
    val label: String,
    val originalDurationMs: Long,
    val remainingMs: Long,
    val endTimeEpochMs: Long? = null,
    val status: TimerStatus,
    val soundId: String? = null,
    val originDevice: String,
    val updatedAtEpochMs: Long,
)

@Serializable
data class ActiveTimerSnapshot(
    val schemaVersion: Int = SyncContracts.SNAPSHOT_SCHEMA_VERSION,
    val sourceDevice: String,
    val generatedAtEpochMs: Long,
    val timers: List<SyncedActiveTimer>,
)

@Serializable
data class SyncedTimerPreset(
    val presetId: String,
    val label: String,
    val durationMs: Long,
    val soundId: String? = null,
    val isFavorite: Boolean = false,
    val updatedAtEpochMs: Long,
)

@Serializable
data class SyncedCustomSound(
    val soundId: String,
    val displayName: String,
    val localFileName: String,
    val sha256: String,
    val updatedAtEpochMs: Long,
)

@Serializable
data class PresetSnapshot(
    val schemaVersion: Int = SyncContracts.SNAPSHOT_SCHEMA_VERSION,
    val generatedAtEpochMs: Long,
    val presets: List<SyncedTimerPreset>,
    val sounds: List<SyncedCustomSound> = emptyList(),
)

fun ActiveTimerEntity.toSynced(): SyncedActiveTimer = SyncedActiveTimer(
    timerId = timerId,
    presetId = presetId,
    label = label,
    originalDurationMs = originalDurationMs,
    remainingMs = remainingMs,
    endTimeEpochMs = endTimeEpochMs,
    status = status,
    soundId = soundId,
    originDevice = originDevice,
    updatedAtEpochMs = updatedAtEpochMs,
)

fun SyncedActiveTimer.toEntity(): ActiveTimerEntity = ActiveTimerEntity(
    timerId = timerId,
    presetId = presetId,
    label = label,
    originalDurationMs = originalDurationMs,
    remainingMs = remainingMs,
    endTimeEpochMs = endTimeEpochMs,
    status = status,
    soundId = soundId,
    originDevice = originDevice,
    updatedAtEpochMs = updatedAtEpochMs,
)

fun TimerPresetEntity.toSynced(): SyncedTimerPreset = SyncedTimerPreset(
    presetId = presetId,
    label = label,
    durationMs = durationMs,
    soundId = soundId,
    isFavorite = isFavorite,
    updatedAtEpochMs = updatedAtEpochMs,
)

fun SyncedTimerPreset.toEntity(): TimerPresetEntity = TimerPresetEntity(
    presetId = presetId,
    label = label,
    durationMs = durationMs,
    soundId = soundId,
    isFavorite = isFavorite,
    updatedAtEpochMs = updatedAtEpochMs,
)

fun CustomSoundEntity.toSynced(): SyncedCustomSound = SyncedCustomSound(
    soundId = soundId,
    displayName = displayName,
    localFileName = localFileName,
    sha256 = sha256,
    updatedAtEpochMs = updatedAtEpochMs,
)

fun SyncedCustomSound.toEntity(): CustomSoundEntity = CustomSoundEntity(
    soundId = soundId,
    displayName = displayName,
    localFileName = localFileName,
    sha256 = sha256,
    updatedAtEpochMs = updatedAtEpochMs,
)
