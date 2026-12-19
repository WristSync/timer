package com.dev.wristsynctimer.shared.database

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Reusable timer preset authored on the phone (`:app`) and synced to the watch (`:wear`).
 *
 * Labels are intentionally non-unique; records are keyed strictly by UUID (`presetId`).
 */
@Entity(
    tableName = "timer_presets",
    foreignKeys = [
        ForeignKey(
            entity = CustomSoundEntity::class,
            parentColumns = ["soundId"],
            childColumns = ["soundId"],
            onDelete = ForeignKey.SET_NULL,
            onUpdate = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["soundId"]),
    ],
)
data class TimerPresetEntity(
    @PrimaryKey
    val presetId: String,
    val label: String,
    val durationMs: Long,
    val soundId: String? = null,
    val isFavorite: Boolean = false,
    val updatedAtEpochMs: Long,
)
