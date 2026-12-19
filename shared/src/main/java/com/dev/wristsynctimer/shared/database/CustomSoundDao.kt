package com.dev.wristsynctimer.shared.database

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface CustomSoundDao {
    @Query(
        """
        SELECT * FROM custom_sounds
        ORDER BY displayName COLLATE NOCASE ASC, updatedAtEpochMs DESC
        """,
    )
    fun observeAllSounds(): Flow<List<CustomSoundEntity>>

    @Query(
        """
        SELECT * FROM custom_sounds
        ORDER BY displayName COLLATE NOCASE ASC, updatedAtEpochMs DESC
        """,
    )
    suspend fun getAllSounds(): List<CustomSoundEntity>

    @Query("SELECT * FROM custom_sounds WHERE soundId = :soundId")
    suspend fun getById(soundId: String): CustomSoundEntity?

    /**
     * Uses `@Upsert` rather than `INSERT OR REPLACE` so updating sound metadata never triggers
     * `ON DELETE SET NULL` on referencing `timer_presets` rows.
     */
    @Upsert
    suspend fun upsert(sound: CustomSoundEntity)

    @Upsert
    suspend fun upsertAll(sounds: List<CustomSoundEntity>)

    @Query("DELETE FROM custom_sounds WHERE soundId = :soundId")
    suspend fun deleteById(soundId: String)

    @Query("DELETE FROM custom_sounds WHERE soundId NOT IN (:retainedSoundIds)")
    suspend fun deleteNotIn(retainedSoundIds: List<String>)

    @Query("DELETE FROM custom_sounds")
    suspend fun deleteAll()

    @Transaction
    suspend fun syncAll(sounds: List<CustomSoundEntity>) {
        if (sounds.isEmpty()) {
            deleteAll()
        } else {
            upsertAll(sounds)
            deleteNotIn(sounds.map { it.soundId })
        }
    }
}
