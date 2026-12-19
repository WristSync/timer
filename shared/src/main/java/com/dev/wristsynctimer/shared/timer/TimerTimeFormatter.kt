package com.dev.wristsynctimer.shared.timer

import java.util.Locale

/**
 * Pure Kotlin duration formatter shared by notifications and timer status text.
 */
object TimerTimeFormatter {
    fun formatDuration(durationMs: Long, locale: Locale = Locale.US): String {
        val clampedMs = durationMs.coerceAtLeast(0L)
        val totalSeconds = if (clampedMs == 0L) 0L else (clampedMs + 999L) / 1000L
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0L) {
            String.format(locale, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(locale, "%02d:%02d", minutes, seconds)
        }
    }
}
