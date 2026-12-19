package com.dev.wristsynctimer.shared.database

import com.dev.wristsynctimer.shared.model.TimerStatus
import org.junit.Assert.assertEquals
import org.junit.Test

class TimerStatusConverterTest {
    private val converter = TimerStatusConverter()

    @Test
    fun roundTripsAllTimerStatusesWithExactNames() {
        val expectedNames = mapOf(
            TimerStatus.RUNNING to "RUNNING",
            TimerStatus.PAUSED to "PAUSED",
            TimerStatus.RINGING to "RINGING",
            TimerStatus.DISMISSED to "DISMISSED",
            TimerStatus.CANCELLED to "CANCELLED",
        )
        assertEquals(TimerStatus.entries.toSet(), expectedNames.keys)

        for (status in TimerStatus.entries) {
            val serialized = converter.fromTimerStatus(status)
            assertEquals(expectedNames[status], serialized)
            assertEquals(status, converter.toTimerStatus(serialized))
        }
    }
}
