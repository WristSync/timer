package com.dev.wristsynctimer.presentation

import com.dev.wristsynctimer.shared.database.ActiveTimerEntity
import com.dev.wristsynctimer.shared.model.TimerStatus

/**
 * Pure Kotlin duration, clamping, countdown, and progress helpers for the Watch UI.
 */
object WatchDurationCalculator {
    const val MIN_HOURS = 0
    const val MAX_HOURS = 23
    const val MIN_MINUTES_OR_SECONDS = 0
    const val MAX_MINUTES_OR_SECONDS = 59

    private const val MS_PER_SECOND = 1_000L
    private const val SECONDS_PER_MINUTE = 60L
    private const val SECONDS_PER_HOUR = 3_600L

    val QUICK_DURATIONS_MS: List<Long> = listOf(
        1L * 60L * MS_PER_SECOND,
        3L * 60L * MS_PER_SECOND,
        5L * 60L * MS_PER_SECOND,
        10L * 60L * MS_PER_SECOND,
        15L * 60L * MS_PER_SECOND,
        30L * 60L * MS_PER_SECOND,
    )

    fun clampHours(value: Int): Int = value.coerceIn(MIN_HOURS, MAX_HOURS)

    fun clampMinutesOrSeconds(value: Int): Int =
        value.coerceIn(MIN_MINUTES_OR_SECONDS, MAX_MINUTES_OR_SECONDS)

    fun toDurationMs(hours: Int, minutes: Int, seconds: Int): Long {
        val safeHours = clampHours(hours).toLong()
        val safeMinutes = clampMinutesOrSeconds(minutes).toLong()
        val safeSeconds = clampMinutesOrSeconds(seconds).toLong()
        return (safeHours * SECONDS_PER_HOUR +
            safeMinutes * SECONDS_PER_MINUTE +
            safeSeconds) * MS_PER_SECOND
    }

    fun computeRemainingMs(timer: ActiveTimerEntity, nowEpochMs: Long): Long = when (timer.status) {
        TimerStatus.RUNNING -> ((timer.endTimeEpochMs ?: nowEpochMs) - nowEpochMs).coerceAtLeast(0L)
        TimerStatus.PAUSED -> timer.remainingMs.coerceAtLeast(0L)
        TimerStatus.RINGING,
        TimerStatus.DISMISSED,
        TimerStatus.CANCELLED,
        -> 0L
    }

    fun computeProgress(timer: ActiveTimerEntity, nowEpochMs: Long): Float {
        if (timer.originalDurationMs <= 0L || timer.status == TimerStatus.RINGING) {
            return 0f
        }
        val remaining = computeRemainingMs(timer, nowEpochMs)
        return (remaining.toFloat() / timer.originalDurationMs.toFloat()).coerceIn(0f, 1f)
    }
}
