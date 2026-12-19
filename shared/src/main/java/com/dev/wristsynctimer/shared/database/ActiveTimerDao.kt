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
     * Returns up to [limit] most recently completed (`DISMISSED` or `CANCELLED`) real timers
     * (excluding synthetic `0L`-duration tombstones created for out-of-order remote dismisses).
     */
    @Query(
        """
        SELECT * FROM active_timers
        WHERE status IN ('DISMISSED', 'CANCELLED')
            AND originalDurationMs > 0
        ORDER BY updatedAtEpochMs DESC, timerId DESC
        LIMIT :limit
        """,
    )
    fun observeRecentTimers(
        limit: Int = DEFAULT_RECENT_TIMERS_LIMIT,
    ): Flow<List<ActiveTimerEntity>>

    /**
     * Deletes terminal tombstone rows whose `updatedAtEpochMs` is strictly older than [cutoffEpochMs],
     * while always retaining the 5 most recent real (`originalDurationMs > 0`) `DISMISSED`/`CANCELLED`
     * rows for the Recent list.
     */
    @Query(
        """
        DELETE FROM active_timers
        WHERE status IN ('DISMISSED', 'CANCELLED')
            AND updatedAtEpochMs < :cutoffEpochMs
            AND timerId NOT IN (
                SELECT timerId FROM active_timers
                WHERE status IN ('DISMISSED', 'CANCELLED')
                    AND originalDurationMs > 0
                ORDER BY updatedAtEpochMs DESC, timerId DESC
                LIMIT 5
            )
        """,
    )
    suspend fun pruneExpiredTombstones(cutoffEpochMs: Long): Int

    @Query("DELETE FROM active_timers WHERE timerId = :timerId")
    suspend fun deleteById(timerId: String)

    companion object {
        const val DEFAULT_RECENT_TIMERS_LIMIT: Int = 5
    }
}
