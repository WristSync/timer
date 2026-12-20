package com.dev.wristsynctimer.presentation

import com.dev.wristsynctimer.permissions.WatchPermissionStatus
import com.dev.wristsynctimer.shared.database.ActiveTimerEntity
import com.dev.wristsynctimer.shared.database.TimerPresetEntity
import com.dev.wristsynctimer.shared.model.TimerStatus

data class WatchTimerUiState(
    val isLoaded: Boolean = false,
    val activeTimers: List<ActiveTimerEntity> = emptyList(),
    val presets: List<TimerPresetEntity> = emptyList(),
    val permissionStatus: WatchPermissionStatus = WatchPermissionStatus(),
) {
    val ringingTimers: List<ActiveTimerEntity>
        get() = activeTimers.filter { it.status == TimerStatus.RINGING }

    val nonRingingTimers: List<ActiveTimerEntity>
        get() = activeTimers.filter { it.status != TimerStatus.RINGING }

    val hasRunningTimers: Boolean
        get() = activeTimers.any { it.status == TimerStatus.RUNNING }

    val favoritePresets: List<TimerPresetEntity>
        get() = presets.filter { it.isFavorite }
}
