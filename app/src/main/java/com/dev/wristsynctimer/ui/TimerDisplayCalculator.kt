package com.dev.wristsynctimer.ui

import com.dev.wristsynctimer.shared.database.ActiveTimerEntity
import com.dev.wristsynctimer.shared.database.TimerPresetEntity
import com.dev.wristsynctimer.shared.model.TimerStatus

/**
 * Pure Kotlin display, duration, progress, and sound-usage helpers for the phone UI.
 */
object TimerDisplayCalculator {
    const val MIN_HOURS = 0
    const val MAX_HOURS = 99
    const val MIN_MINUTES_OR_SECONDS = 0
    const val MAX_MINUTES_OR_SECONDS = 59

    private const val MS_PER_SECOND = 1_000L
    private const val SECONDS_PER_MINUTE = 60L
    private const val SECONDS_PER_HOUR = 3_600L

    data class DurationParts(
        val hours: Int,
        val minutes: Int,
        val seconds: Int,
    )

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

    fun clampHours(value: Int): Int = value.coerceIn(MIN_HOURS, MAX_HOURS)

    fun clampMinutesOrSeconds(value: Int): Int =
        value.coerceIn(MIN_MINUTES_OR_SECONDS, MAX_MINUTES_OR_SECONDS)

    fun toDurationMs(hours: Int, minutes: Int, seconds: Int): Long {
        val safeHours = clampHours(hours).toLong()
        val safeMinutes = clampMinutesOrSeconds(minutes).toLong()
        val safeSeconds = clampMinutesOrSeconds(seconds).toLong()
        val totalSeconds = safeHours * SECONDS_PER_HOUR +
            safeMinutes * SECONDS_PER_MINUTE +
            safeSeconds
        return totalSeconds * MS_PER_SECOND
    }

    fun splitDurationMs(durationMs: Long): DurationParts {
        val clampedMs = durationMs.coerceAtLeast(0L)
        val totalSeconds = clampedMs / MS_PER_SECOND
        val rawHours = totalSeconds / SECONDS_PER_HOUR
        val clampedHours = rawHours.coerceAtMost(MAX_HOURS.toLong()).toInt()
        val remainingAfterHours = if (rawHours > MAX_HOURS.toLong()) {
            SECONDS_PER_HOUR - 1L
        } else {
            totalSeconds % SECONDS_PER_HOUR
        }
        val minutes = (remainingAfterHours / SECONDS_PER_MINUTE).toInt()
        val seconds = (remainingAfterHours % SECONDS_PER_MINUTE).toInt()
        return DurationParts(hours = clampedHours, minutes = minutes, seconds = seconds)
    }

    fun countPresetsUsingSound(soundId: String, presets: List<TimerPresetEntity>): Int =
        presets.count { it.soundId == soundId }

    fun countActiveTimersUsingSound(soundId: String, activeTimers: List<ActiveTimerEntity>): Int =
        activeTimers.count { !it.status.isTerminal && it.soundId == soundId }

    fun isSoundDeletable(
        soundId: String,
        presets: List<TimerPresetEntity>,
        activeTimers: List<ActiveTimerEntity>,
    ): Boolean = countPresetsUsingSound(soundId, presets) == 0 &&
        countActiveTimersUsingSound(soundId, activeTimers) == 0
}
