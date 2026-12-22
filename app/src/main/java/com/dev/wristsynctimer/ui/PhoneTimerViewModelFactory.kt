package com.dev.wristsynctimer.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.dev.wristsynctimer.AppContainer

/**
 * Manual DI [ViewModelProvider.Factory] for creating [PhoneTimerViewModel] from [AppContainer].
 */
class PhoneTimerViewModelFactory(
    private val container: AppContainer,
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(PhoneTimerViewModel::class.java)) {
            return PhoneTimerViewModel(
                timerController = container.timerController,
                presetSyncController = container.presetSyncController,
                soundImporter = container.soundImporter,
                permissionChecker = container.permissionChecker,
                themePreferences = container.themePreferences,
                soundPreviewPlayer = container.soundPreviewPlayer,
            ) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
    }
}
