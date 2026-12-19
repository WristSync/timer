package com.dev.wristsynctimer.shared.database

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface ActiveTimerDao {
    @Query(
        """
        SELECT * FROM active_timers
        WHERE status NOT IN ('DISMISSED', 'CANCELLED')
        ORDER BY
            CASE
                WHEN status = 'RINGING' THEN 0
                WHEN status = 'RUNNING' THEN 1
                ELSE 2
            END,
            COALESCE(endTimeEpochMs, 9223372036854775807) ASC,
            updatedAtEpochMs DESC
        """,
    )
    fun observeActiveTimers(): Flow<List<ActiveTimerEntity>>

    @Query(
        """
        SELECT * FROM active_timers
        WHERE status NOT IN ('DISMISSED', 'CANCELLED')
        ORDER BY
            CASE
                WHEN status = 'RINGING' THEN 0
                WHEN status = 'RUNNING' THEN 1
                ELSE 2
            END,
            COALESCE(endTimeEpochMs, 9223372036854775807) ASC,
            updatedAtEpochMs DESC
        """,
    )
    suspend fun getActiveTimers(): List<ActiveTimerEntity>

    @Query(
        """
        SELECT * FROM active_timers
        WHERE timerId = :timerId
            AND status NOT IN ('DISMISSED', 'CANCELLED')
        """,
    )
    fun observeActiveTimerById(timerId: String): Flow<ActiveTimerEntity?>

    /**
     * Includes tombstone rows (`DISMISSED`, `CANCELLED`) so callers can run conflict resolution.
     */
    @Query("SELECT * FROM active_timers WHERE timerId = :timerId")
    suspend fun getById(timerId: String): ActiveTimerEntity?

    /**
     * Includes tombstone rows (`DISMISSED`, `CANCELLED`) for snapshot sync and reconciliation.
     */
    @Query("SELECT * FROM active_timers")
    suspend fun getAllIncludingTombstones(): List<ActiveTimerEntity>

    @Query(
        """
        SELECT * FROM active_timers
        WHERE status = 'RUNNING' AND endTimeEpochMs IS NOT NULL
        ORDER BY endTimeEpochMs ASC
        LIMIT 1
        """,
    )
    fun observeNextExpiringTimer(): Flow<ActiveTimerEntity?>

    @Query(
        """
        SELECT * FROM active_timers
        WHERE status = 'RUNNING' AND endTimeEpochMs IS NOT NULL
        ORDER BY endTimeEpochMs ASC
        LIMIT 1
        """,
    )
    suspend fun getNextExpiringTimer(): ActiveTimerEntity?

    @Upsert
    suspend fun upsert(timer: ActiveTimerEntity)

    @Upsert
    suspend fun upsertAll(timers: List<ActiveTimerEntity>)

    /**
     * Deletes terminal tombstone rows whose `updatedAtEpochMs` is strictly older than [cutoffEpochMs].
     */
    @Query(
        """
        DELETE FROM active_timers
        WHERE status IN ('DISMISSED', 'CANCELLED')
            AND updatedAtEpochMs < :cutoffEpochMs
        """,
    )
    suspend fun pruneExpiredTombstones(cutoffEpochMs: Long): Int

    @Query("DELETE FROM active_timers WHERE timerId = :timerId")
    suspend fun deleteById(timerId: String)
}
