package com.dev.wristsynctimer.shared.database

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.dev.wristsynctimer.shared.model.TimerStatus

/**
 * Active or tombstoned timer instance mirrored between phone and watch.
 *
 * No foreign keys are enforced on `presetId` or `soundId` so timers remain intact when presets or
 * sounds are edited/deleted or arrive out of order across devices. Labels are non-unique.
 */
@Entity(
    tableName = "active_timers",
    indices = [
        Index(value = ["status", "updatedAtEpochMs"]),
    ],
)
data class ActiveTimerEntity(
    @PrimaryKey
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
