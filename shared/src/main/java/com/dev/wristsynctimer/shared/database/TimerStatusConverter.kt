package com.dev.wristsynctimer.shared.database

import androidx.room.TypeConverter
import com.dev.wristsynctimer.shared.model.TimerStatus

/**
 * Room [TypeConverter] mapping [TimerStatus] values to and from their exact enum names.
 */
class TimerStatusConverter {
    @TypeConverter
    fun fromTimerStatus(status: TimerStatus): String = status.name

    @TypeConverter
    fun toTimerStatus(value: String): TimerStatus = TimerStatus.valueOf(value)
}
