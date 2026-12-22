package com.dev.wristsynctimer.ui

import com.dev.wristsynctimer.permissions.PhonePermissionStatus
import com.dev.wristsynctimer.shared.database.ActiveTimerEntity
import com.dev.wristsynctimer.shared.database.CustomSoundEntity
import com.dev.wristsynctimer.shared.database.TimerPresetEntity
import com.dev.wristsynctimer.shared.model.TimerStatus
import com.dev.wristsynctimer.ui.theme.ThemeMode

enum class PhoneDestination {
    ACTIVE_TIMERS,
    PRESETS,
}

data class PhoneTimerUiState(
    val isLoaded: Boolean = false,
    val activeTimers: List<ActiveTimerEntity> = emptyList(),
    val recentTimers: List<ActiveTimerEntity> = emptyList(),
    val promotedTimerIds: Set<String> = emptySet(),
    val presets: List<TimerPresetEntity> = emptyList(),
    val customSounds: List<CustomSoundEntity> = emptyList(),
    val previewingSoundId: String? = null,
    val permissionStatus: PhonePermissionStatus = PhonePermissionStatus(),
    val isImportingSound: Boolean = false,
    val userMessage: String? = null,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
) {
    val ringingTimers: List<ActiveTimerEntity>
        get() = activeTimers.filter { it.status == TimerStatus.RINGING }

    val nonRingingTimers: List<ActiveTimerEntity>
        get() = activeTimers.filter { it.status != TimerStatus.RINGING }

    val hasRunningTimers: Boolean
        get() = activeTimers.any { it.status == TimerStatus.RUNNING }

    val soundsById: Map<String, CustomSoundEntity>
        get() = customSounds.associateBy { it.soundId }

    fun canSaveAsPreset(timer: ActiveTimerEntity): Boolean =
        timer.presetId == null &&
            timer.originalDurationMs > 0L &&
            timer.timerId !in promotedTimerIds
}
