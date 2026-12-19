package com.dev.wristsynctimer.shared.timer

import org.junit.Assert.assertEquals
import org.junit.Test

class TimerTimeFormatterTest {
    @Test
    fun formatDuration_handlesZeroNegativeSubSecondMinutesAndHours() {
        assertEquals("00:00", TimerTimeFormatter.formatDuration(0L))
        assertEquals("00:00", TimerTimeFormatter.formatDuration(-5_000L))
        assertEquals("00:01", TimerTimeFormatter.formatDuration(1L))
        assertEquals("00:01", TimerTimeFormatter.formatDuration(999L))
        assertEquals("00:01", TimerTimeFormatter.formatDuration(1_000L))
        assertEquals("00:02", TimerTimeFormatter.formatDuration(1_001L))
        assertEquals("01:05", TimerTimeFormatter.formatDuration(65_000L))
        assertEquals("59:59", TimerTimeFormatter.formatDuration(3_599_000L))
        assertEquals("1:00:00", TimerTimeFormatter.formatDuration(3_600_000L))
        assertEquals("2:03:04", TimerTimeFormatter.formatDuration(7_384_000L))
    }
}
