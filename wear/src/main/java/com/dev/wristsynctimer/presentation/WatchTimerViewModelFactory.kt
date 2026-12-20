package com.dev.wristsynctimer.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.dev.wristsynctimer.AppContainer

/**
 * Manual DI [ViewModelProvider.Factory] for creating [WatchTimerViewModel] from [AppContainer].
 */
class WatchTimerViewModelFactory(
    private val container: AppContainer,
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(WatchTimerViewModel::class.java)) {
            return WatchTimerViewModel(
                timerController = container.timerController,
                timerPresetDao = container.timerPresetDao,
                permissionChecker = container.permissionChecker,
                onNotificationsPermissionGranted = {
                    val activeTimers = container.timerController.getActiveTimers()
                    container.notificationHelper.syncActiveTimerNotifications(activeTimers)
                },
            ) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
    }
}
