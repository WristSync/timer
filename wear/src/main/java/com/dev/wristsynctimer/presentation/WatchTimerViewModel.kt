package com.dev.wristsynctimer.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dev.wristsynctimer.permissions.WatchPermissionChecker
import com.dev.wristsynctimer.shared.database.ActiveTimerEntity
import com.dev.wristsynctimer.shared.database.TimerPresetDao
import com.dev.wristsynctimer.shared.database.TimerPresetEntity
import com.dev.wristsynctimer.shared.model.TimerStatus
import com.dev.wristsynctimer.shared.timer.LocalTimerController
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Coordinates Watch UI state and user actions across [LocalTimerController], [TimerPresetDao],
 * and [WatchPermissionChecker]. Presets are strictly read-only on `:wear`.
 */
class WatchTimerViewModel(
    private val timerController: LocalTimerController,
    private val timerPresetDao: TimerPresetDao,
    private val permissionChecker: WatchPermissionChecker,
    private val onNotificationsPermissionGranted: suspend () -> Unit = {},
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {

    private val permissionStatusFlow = MutableStateFlow(permissionChecker.check())

    val uiState: StateFlow<WatchTimerUiState> = combine(
        timerController.observeActiveTimers(),
        timerPresetDao.observeAllPresets(),
        permissionStatusFlow,
    ) { activeTimers, presets, permissionStatus ->
        WatchTimerUiState(
            isLoaded = true,
            activeTimers = activeTimers,
            presets = presets,
            permissionStatus = permissionStatus,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
        initialValue = WatchTimerUiState(
            isLoaded = false,
            permissionStatus = permissionStatusFlow.value,
        ),
    )

    fun refreshPermissions() {
        val previous = permissionStatusFlow.value
        val updated = permissionChecker.check()
        permissionStatusFlow.value = updated
        if (previous.needsPostNotifications && !updated.needsPostNotifications) {
            viewModelScope.launch {
                withContext(ioDispatcher) {
                    onNotificationsPermissionGranted()
                }
            }
        }
    }

    fun startPreset(preset: TimerPresetEntity) {
        viewModelScope.launch {
            withContext(ioDispatcher) {
                timerController.startPreset(preset)
            }
        }
    }

    fun startPresetById(presetId: String) {
        if (presetId.isBlank()) return
        viewModelScope.launch {
            withContext(ioDispatcher) {
                val preset = timerPresetDao.getById(presetId) ?: return@withContext
                timerController.startPreset(preset)
            }
        }
    }

    fun startAdHocTimer(
        durationMs: Long,
        label: String = DEFAULT_TIMER_LABEL,
    ) {
        if (durationMs <= 0L) return
        val normalizedLabel = label.trim().ifBlank { DEFAULT_TIMER_LABEL }
        viewModelScope.launch {
            withContext(ioDispatcher) {
                timerController.startTimer(
                    label = normalizedLabel,
                    durationMs = durationMs,
                    presetId = null,
                    soundId = null,
                )
            }
        }
    }

    fun pauseTimer(timerId: String) {
        viewModelScope.launch {
            withContext(ioDispatcher) {
                timerController.pauseTimer(timerId)
            }
        }
    }

    fun resumeTimer(timerId: String) {
        viewModelScope.launch {
            withContext(ioDispatcher) {
                timerController.resumeTimer(timerId)
            }
        }
    }

    fun restartTimer(timerId: String) {
        viewModelScope.launch {
            withContext(ioDispatcher) {
                timerController.restartTimer(timerId)
            }
        }
    }

    fun dismissTimer(timer: ActiveTimerEntity) {
        val terminalStatus = if (timer.status == TimerStatus.RINGING) {
            TimerStatus.DISMISSED
        } else {
            TimerStatus.CANCELLED
        }
        viewModelScope.launch {
            withContext(ioDispatcher) {
                timerController.dismissTimer(
                    timerId = timer.timerId,
                    terminalStatus = terminalStatus,
                )
            }
        }
    }

    fun stopAllRingingTimers() {
        val ringingIds = uiState.value.ringingTimers.map { it.timerId }
        if (ringingIds.isEmpty()) return
        viewModelScope.launch {
            withContext(ioDispatcher) {
                for (timerId in ringingIds) {
                    timerController.dismissTimer(
                        timerId = timerId,
                        terminalStatus = TimerStatus.DISMISSED,
                    )
                }
            }
        }
    }

    fun onForegroundTimerExpired(timerId: String) {
        viewModelScope.launch {
            withContext(ioDispatcher) {
                timerController.onTimerExpired(timerId)
            }
        }
    }

    private companion object {
        const val STOP_TIMEOUT_MILLIS = 5_000L
        const val DEFAULT_TIMER_LABEL = "Timer"
    }
}
