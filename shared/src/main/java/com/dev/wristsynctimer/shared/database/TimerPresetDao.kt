package com.dev.wristsynctimer.shared.database

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface TimerPresetDao {
    @Query(
        """
        SELECT * FROM timer_presets
        ORDER BY isFavorite DESC, label COLLATE NOCASE ASC, updatedAtEpochMs DESC
        """,
    )
    fun observeAllPresets(): Flow<List<TimerPresetEntity>>

    @Query(
        """
        SELECT * FROM timer_presets
        WHERE isFavorite = 1
        ORDER BY label COLLATE NOCASE ASC, updatedAtEpochMs DESC
        """,
    )
    fun observeFavoritePresets(): Flow<List<TimerPresetEntity>>

    @Query(
        """
        SELECT * FROM timer_presets
        ORDER BY isFavorite DESC, label COLLATE NOCASE ASC, updatedAtEpochMs DESC
        """,
    )
    suspend fun getAllPresets(): List<TimerPresetEntity>

    @Query(
        """
        SELECT * FROM timer_presets
        WHERE isFavorite = 1
        ORDER BY label COLLATE NOCASE ASC, updatedAtEpochMs DESC
        """,
    )
    suspend fun getFavoritePresets(): List<TimerPresetEntity>

    @Query("SELECT * FROM timer_presets WHERE presetId = :presetId")
    suspend fun getById(presetId: String): TimerPresetEntity?

    @Upsert
    suspend fun upsert(preset: TimerPresetEntity)

    @Upsert
    suspend fun upsertAll(presets: List<TimerPresetEntity>)

    @Query("DELETE FROM timer_presets WHERE presetId = :presetId")
    suspend fun deleteById(presetId: String)

    @Query("DELETE FROM timer_presets")
    suspend fun deleteAll()

    @Transaction
    suspend fun replaceAll(presets: List<TimerPresetEntity>) {
        deleteAll()
        if (presets.isNotEmpty()) {
            upsertAll(presets)
        }
    }
}
