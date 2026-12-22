package com.dev.wristsynctimer.widget

import com.dev.wristsynctimer.shared.database.ActiveTimerDao
import com.dev.wristsynctimer.shared.database.ActiveTimerEntity
import com.dev.wristsynctimer.shared.model.TimerStatus
import kotlinx.coroutines.flow.first

enum class WidgetTimerRowKind {
    RINGING,
    RUNNING,
    PAUSED,
    RECENT,
}

data class WidgetTimerRow(
    val timer: ActiveTimerEntity,
    val kind: WidgetTimerRowKind,
) {
    val timerId: String
        get() = timer.timerId
}

/**
 * Pure Kotlin planner that orders active and recent timers for the scrollable phone home screen
 * widget and provides deterministic row IDs and remaining-duration calculations.
 */
object TimerWidgetItemPlanner {
    const val MAX_RECENT_TIMERS: Int = ActiveTimerDao.DEFAULT_RECENT_TIMERS_LIMIT

    private const val FNV_OFFSET_BASIS: Long = -0x340d631b7bdddcdbL // 0xcbf29ce484222325UL
    private const val FNV_PRIME: Long = 0x100000001b3L

    private val ringingComparator: Comparator<ActiveTimerEntity> =
        compareBy<ActiveTimerEntity> { it.endTimeEpochMs ?: Long.MAX_VALUE }
            .thenByDescending { it.updatedAtEpochMs }
            .thenBy { it.timerId }

    private val runningComparator: Comparator<ActiveTimerEntity> =
        compareBy<ActiveTimerEntity> { it.endTimeEpochMs ?: Long.MAX_VALUE }
            .thenByDescending { it.updatedAtEpochMs }
            .thenBy { it.timerId }

    private val pausedComparator: Comparator<ActiveTimerEntity> =
        compareByDescending<ActiveTimerEntity> { it.updatedAtEpochMs }
            .thenBy { it.timerId }

    private val recentComparator: Comparator<ActiveTimerEntity> =
        compareByDescending<ActiveTimerEntity> { it.updatedAtEpochMs }
            .thenByDescending { it.timerId }

    fun plan(
        activeTimers: List<ActiveTimerEntity>,
        recentTimers: List<ActiveTimerEntity>,
        maxRecentTimers: Int = MAX_RECENT_TIMERS,
    ): List<WidgetTimerRow> {
        val uniqueActiveById = LinkedHashMap<String, ActiveTimerEntity>(activeTimers.size)
        for (timer in activeTimers) {
            if (timer.status.isActive) {
                uniqueActiveById[timer.timerId] = timer
            }
        }

        val ringing = uniqueActiveById.values
            .filter { it.status == TimerStatus.RINGING }
            .sortedWith(ringingComparator)
            .map { WidgetTimerRow(timer = it, kind = WidgetTimerRowKind.RINGING) }

        val running = uniqueActiveById.values
            .filter { it.status == TimerStatus.RUNNING }
            .sortedWith(runningComparator)
            .map { WidgetTimerRow(timer = it, kind = WidgetTimerRowKind.RUNNING) }

        val paused = uniqueActiveById.values
            .filter { it.status == TimerStatus.PAUSED }
            .sortedWith(pausedComparator)
            .map { WidgetTimerRow(timer = it, kind = WidgetTimerRowKind.PAUSED) }

        val limit = maxRecentTimers.coerceAtLeast(0)
        val uniqueRecentById = LinkedHashMap<String, ActiveTimerEntity>(recentTimers.size)
        for (timer in recentTimers) {
            if (
                timer.status.isTerminal &&
                timer.originalDurationMs > 0L &&
                timer.timerId !in uniqueActiveById
            ) {
                uniqueRecentById[timer.timerId] = timer
            }
        }
        val recent = if (limit == 0) {
            emptyList()
        } else {
            uniqueRecentById.values
                .sortedWith(recentComparator)
                .take(limit)
                .map { WidgetTimerRow(timer = it, kind = WidgetTimerRowKind.RECENT) }
        }

        return buildList(ringing.size + running.size + paused.size + recent.size) {
            addAll(ringing)
            addAll(running)
            addAll(paused)
            addAll(recent)
        }
    }

    suspend fun loadRows(
        activeTimerDao: ActiveTimerDao,
        maxRecentTimers: Int = MAX_RECENT_TIMERS,
    ): List<WidgetTimerRow> {
        val activeTimers = activeTimerDao.getActiveTimers()
        val recentTimers = if (maxRecentTimers > 0) {
            activeTimerDao.observeRecentTimers(maxRecentTimers).first()
        } else {
            emptyList()
        }
        return plan(
            activeTimers = activeTimers,
            recentTimers = recentTimers,
            maxRecentTimers = maxRecentTimers,
        )
    }

    fun computeRemainingMs(timer: ActiveTimerEntity, nowEpochMs: Long): Long = when (timer.status) {
        TimerStatus.RUNNING -> ((timer.endTimeEpochMs ?: nowEpochMs) - nowEpochMs).coerceAtLeast(0L)
        TimerStatus.PAUSED -> timer.remainingMs.coerceAtLeast(0L)
        TimerStatus.RINGING,
        TimerStatus.DISMISSED,
        TimerStatus.CANCELLED,
        -> 0L
    }

    fun computeChronometerBaseElapsedMs(
        timer: ActiveTimerEntity,
        nowEpochMs: Long,
        nowElapsedRealtimeMs: Long,
    ): Long {
        val remainingMs = computeRemainingMs(timer = timer, nowEpochMs = nowEpochMs)
        return nowElapsedRealtimeMs + remainingMs
    }

    fun stableItemId(row: WidgetTimerRow): Long {
        val key = "${row.kind.name}:${row.timerId}"
        var hash = FNV_OFFSET_BASIS
        for (ch in key) {
            hash = hash xor ch.code.toLong()
            hash *= FNV_PRIME
        }
        return hash
    }
}
