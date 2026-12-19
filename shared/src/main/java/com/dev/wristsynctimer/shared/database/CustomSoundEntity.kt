package com.dev.wristsynctimer.shared.database

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Custom `.mp3` alert sound metadata authored on the phone and synced to the watch.
 *
 * Audio files are stored locally under `filesDir/sounds/<localFileName>`.
 */
@Entity(tableName = "custom_sounds")
data class CustomSoundEntity(
    @PrimaryKey
    val soundId: String,
    val displayName: String,
    val localFileName: String,
    val sha256: String,
    val updatedAtEpochMs: Long,
)
