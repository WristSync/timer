package com.dev.wristsynctimer.ui

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dev.wristsynctimer.permissions.PhonePermissionChecker
import com.dev.wristsynctimer.permissions.PhonePermissionStatus
import com.dev.wristsynctimer.shared.database.ActiveTimerEntity
import com.dev.wristsynctimer.shared.database.CustomSoundEntity
import com.dev.wristsynctimer.shared.database.TimerPresetEntity
import com.dev.wristsynctimer.shared.model.TimerStatus
import com.dev.wristsynctimer.shared.sync.PhonePresetSyncController
import com.dev.wristsynctimer.shared.timer.LocalTimerController
import com.dev.wristsynctimer.sound.PhoneSoundImporter
import java.util.UUID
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
 * Coordinates phone UI state and user actions across [LocalTimerController],
 * [PhonePresetSyncController], [PhoneSoundImporter], and [PhonePermissionChecker].
 */
class PhoneTimerViewModel(
    private val timerController: LocalTimerController,
    private val presetSyncController: PhonePresetSyncController,
    private val soundImporter: PhoneSoundImporter,
    private val permissionChecker: PhonePermissionChecker,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val clock: () -> Long = System::currentTimeMillis,
    private val uuidProvider: () -> String = { UUID.randomUUID().toString() },
) : ViewModel() {

    private val permissionStatusFlow = MutableStateFlow(permissionChecker.check())
    private val isImportingSoundFlow = MutableStateFlow(false)
    private val userMessageFlow = MutableStateFlow<String?>(null)

    private val localUiFlow = combine(
        permissionStatusFlow,
        isImportingSoundFlow,
        userMessageFlow,
    ) { permissionStatus, isImporting, message ->
        LocalUiFlags(
            permissionStatus = permissionStatus,
            isImportingSound = isImporting,
            userMessage = message,
        )
    }

    val uiState: StateFlow<PhoneTimerUiState> = combine(
        timerController.observeActiveTimers(),
        presetSyncController.observePresets(),
        presetSyncController.observeCustomSounds(),
        localUiFlow,
    ) { activeTimers, presets, customSounds, localFlags ->
        PhoneTimerUiState(
            isLoaded = true,
            activeTimers = activeTimers,
            presets = presets,
            customSounds = customSounds,
            permissionStatus = localFlags.permissionStatus,
            isImportingSound = localFlags.isImportingSound,
            userMessage = localFlags.userMessage,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
        initialValue = PhoneTimerUiState(
            isLoaded = false,
            permissionStatus = permissionStatusFlow.value,
        ),
    )

    fun refreshPermissions() {
        permissionStatusFlow.value = permissionChecker.check()
    }

    fun startAdHocTimer(label: String, durationMs: Long, soundId: String?) {
        if (durationMs <= 0L) return
        val normalizedLabel = label.trim().ifBlank { DEFAULT_TIMER_LABEL }
        viewModelScope.launch {
            withContext(ioDispatcher) {
                timerController.startTimer(
                    label = normalizedLabel,
                    durationMs = durationMs,
                    presetId = null,
                    soundId = soundId,
                )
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

    fun savePreset(
        existingPresetId: String?,
        label: String,
        durationMs: Long,
        isFavorite: Boolean,
        soundId: String?,
    ) {
        if (durationMs <= 0L) return
        val normalizedLabel = label.trim().ifBlank { DEFAULT_TIMER_LABEL }
        val preset = TimerPresetEntity(
            presetId = existingPresetId ?: uuidProvider(),
            label = normalizedLabel,
            durationMs = durationMs,
            soundId = soundId,
            isFavorite = isFavorite,
            updatedAtEpochMs = clock(),
        )
        viewModelScope.launch {
            withContext(ioDispatcher) {
                presetSyncController.upsertPreset(preset)
            }
        }
    }

    fun togglePresetFavorite(preset: TimerPresetEntity) {
        val updated = preset.copy(
            isFavorite = !preset.isFavorite,
            updatedAtEpochMs = clock(),
        )
        viewModelScope.launch {
            withContext(ioDispatcher) {
                presetSyncController.upsertPreset(updated)
            }
        }
    }

    fun deletePreset(presetId: String) {
        viewModelScope.launch {
            withContext(ioDispatcher) {
                presetSyncController.deletePreset(presetId)
            }
        }
    }

    fun importCustomSound(uri: Uri, onImported: ((CustomSoundEntity) -> Unit)? = null) {
        if (isImportingSoundFlow.value) return
        isImportingSoundFlow.value = true
        viewModelScope.launch {
            try {
                val result = withContext(ioDispatcher) {
                    soundImporter.importSound(uri)
                }
                result
                    .onSuccess { imported ->
                        userMessageFlow.value = "Imported \"${imported.displayName}\""
                        onImported?.invoke(imported)
                    }
                    .onFailure { error ->
                        val reason = error.message?.takeIf { it.isNotBlank() } ?: "Unknown error"
                        userMessageFlow.value = "Could not import sound: $reason"
                    }
            } finally {
                isImportingSoundFlow.value = false
            }
        }
    }

    fun deleteCustomSound(soundId: String) {
        val currentState = uiState.value
        val sound = currentState.soundsById[soundId]
        val isDeletable = TimerDisplayCalculator.isSoundDeletable(
            soundId = soundId,
            presets = currentState.presets,
            activeTimers = currentState.activeTimers,
        )
        if (!isDeletable) {
            userMessageFlow.value =
                "Remove this sound from presets and active timers before deleting."
            return
        }
        viewModelScope.launch {
            withContext(ioDispatcher) {
                presetSyncController.deleteCustomSound(soundId)
            }
            val label = sound?.displayName ?: "Custom sound"
            userMessageFlow.value = "Deleted \"$label\""
        }
    }

    fun consumeUserMessage() {
        userMessageFlow.value = null
    }

    private data class LocalUiFlags(
        val permissionStatus: PhonePermissionStatus,
        val isImportingSound: Boolean,
        val userMessage: String?,
    )

    private companion object {
        const val STOP_TIMEOUT_MILLIS = 5_000L
        const val DEFAULT_TIMER_LABEL = "Timer"
    }
}
