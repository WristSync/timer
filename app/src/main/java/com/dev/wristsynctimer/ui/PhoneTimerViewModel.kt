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
import com.dev.wristsynctimer.sound.SoundPreviewPlayer
import com.dev.wristsynctimer.sound.SoundPreviewToggleResult
import com.dev.wristsynctimer.ui.theme.ThemeMode
import com.dev.wristsynctimer.ui.theme.ThemePreferences
import java.util.UUID
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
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
    private val themePreferences: ThemePreferences,
    private val soundPreviewPlayer: SoundPreviewPlayer? = null,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val clock: () -> Long = System::currentTimeMillis,
    private val uuidProvider: () -> String = { UUID.randomUUID().toString() },
) : ViewModel() {

    private val permissionStatusFlow = MutableStateFlow(permissionChecker.check())
    private val isImportingSoundFlow = MutableStateFlow(false)
    private val userMessageFlow = MutableStateFlow<String?>(null)
    private val promotedPresetByTimerIdFlow = MutableStateFlow<Map<String, String>>(emptyMap())
    private val emptyPreviewingSoundIdFlow = MutableStateFlow<String?>(null)
    private val savingPresetTimerIds = mutableSetOf<String>()

    private val localUiFlow = combine(
        permissionStatusFlow,
        isImportingSoundFlow,
        userMessageFlow,
        themePreferences.themeMode,
        combine(
            promotedPresetByTimerIdFlow,
            soundPreviewPlayer?.previewingSoundId ?: emptyPreviewingSoundIdFlow,
            ::Pair,
        ),
    ) { permissionStatus, isImporting, message, themeMode, (promotedPresetByTimerId, previewingSoundId) ->
        LocalUiFlags(
            permissionStatus = permissionStatus,
            isImportingSound = isImporting,
            userMessage = message,
            themeMode = themeMode,
            promotedPresetByTimerId = promotedPresetByTimerId,
            previewingSoundId = previewingSoundId,
        )
    }

    val uiState: StateFlow<PhoneTimerUiState> = combine(
        timerController.observeActiveTimers(),
        timerController.observeRecentTimers(),
        presetSyncController.observePresets(),
        presetSyncController.observeCustomSounds(),
        localUiFlow,
    ) { activeTimers, recentTimers, presets, customSounds, localFlags ->
        val existingPresetIds = presets.mapTo(HashSet(presets.size)) { it.presetId }
        val activePromotedTimerIds = localFlags.promotedPresetByTimerId
            .filterValues { it in existingPresetIds }
            .keys
        PhoneTimerUiState(
            isLoaded = true,
            activeTimers = activeTimers,
            recentTimers = recentTimers,
            promotedTimerIds = activePromotedTimerIds,
            presets = presets,
            customSounds = customSounds,
            previewingSoundId = localFlags.previewingSoundId,
            permissionStatus = localFlags.permissionStatus,
            isImportingSound = localFlags.isImportingSound,
            userMessage = localFlags.userMessage,
            themeMode = localFlags.themeMode,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
        initialValue = PhoneTimerUiState(
            isLoaded = false,
            permissionStatus = permissionStatusFlow.value,
            themeMode = themePreferences.themeMode.value,
        ),
    )

    fun refreshPermissions() {
        permissionStatusFlow.value = permissionChecker.check()
    }

    fun setThemeMode(mode: ThemeMode) {
        themePreferences.setThemeMode(mode)
    }

    fun startAdHocTimer(
        label: String,
        durationMs: Long,
        soundId: String?,
        saveAsPreset: Boolean = false,
    ) {
        if (durationMs <= 0L) return
        val normalizedLabel = label.trim().ifBlank { DEFAULT_TIMER_LABEL }
        viewModelScope.launch {
            if (saveAsPreset) {
                withContext(ioDispatcher) {
                    val validSoundId = resolveValidSoundId(soundId)
                    val preset = TimerPresetEntity(
                        presetId = uuidProvider(),
                        label = normalizedLabel,
                        durationMs = durationMs,
                        soundId = validSoundId,
                        isFavorite = false,
                        updatedAtEpochMs = clock(),
                    )
                    presetSyncController.upsertPreset(preset)
                    timerController.startPreset(preset)
                }
                userMessageFlow.value = "Saved \"$normalizedLabel\" as preset"
            } else {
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

    fun restartRecentTimer(timer: ActiveTimerEntity) {
        if (timer.originalDurationMs <= 0L) return
        val normalizedLabel = timer.label.trim().ifBlank { DEFAULT_TIMER_LABEL }
        viewModelScope.launch {
            withContext(ioDispatcher) {
                val linkedPresetId = timer.presetId ?: promotedPresetByTimerIdFlow.value[timer.timerId]
                    ?.takeIf { promotedId ->
                        presetSyncController.observePresets().first().any { it.presetId == promotedId }
                    }
                val validSoundId = resolveValidSoundId(timer.soundId)
                timerController.startTimer(
                    label = normalizedLabel,
                    durationMs = timer.originalDurationMs,
                    presetId = linkedPresetId,
                    soundId = validSoundId,
                )
            }
        }
    }

    fun saveTimerAsPreset(timer: ActiveTimerEntity) {
        if (timer.presetId != null || timer.originalDurationMs <= 0L) return
        if (timer.timerId in uiState.value.promotedTimerIds) return
        if (!savingPresetTimerIds.add(timer.timerId)) return

        val normalizedLabel = timer.label.trim().ifBlank { DEFAULT_TIMER_LABEL }
        viewModelScope.launch {
            try {
                val savedPreset = withContext(ioDispatcher) {
                    val validSoundId = resolveValidSoundId(timer.soundId)
                    val preset = TimerPresetEntity(
                        presetId = uuidProvider(),
                        label = normalizedLabel,
                        durationMs = timer.originalDurationMs,
                        soundId = validSoundId,
                        isFavorite = false,
                        updatedAtEpochMs = clock(),
                    )
                    presetSyncController.upsertPreset(preset)
                }
                promotedPresetByTimerIdFlow.value =
                    promotedPresetByTimerIdFlow.value + (timer.timerId to savedPreset.presetId)
                userMessageFlow.value = "Saved \"$normalizedLabel\" as preset"
            } finally {
                savingPresetTimerIds.remove(timer.timerId)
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

    fun toggleSoundPreview(sound: CustomSoundEntity) {
        val player = soundPreviewPlayer ?: return
        if (player.togglePreview(sound) == SoundPreviewToggleResult.FAILED) {
            userMessageFlow.value = "Could not play \"${sound.displayName}\""
        }
    }

    fun stopSoundPreview() {
        soundPreviewPlayer?.stop()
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
        soundPreviewPlayer?.stopIfPlaying(soundId)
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

    override fun onCleared() {
        soundPreviewPlayer?.release()
    }

    private suspend fun resolveValidSoundId(soundId: String?): String? {
        if (soundId == null) return null
        val sounds = presetSyncController.observeCustomSounds().first()
        return soundId.takeIf { id -> sounds.any { it.soundId == id } }
    }

    private data class LocalUiFlags(
        val permissionStatus: PhonePermissionStatus,
        val isImportingSound: Boolean,
        val userMessage: String?,
        val themeMode: ThemeMode,
        val promotedPresetByTimerId: Map<String, String>,
        val previewingSoundId: String?,
    )

    private companion object {
        const val STOP_TIMEOUT_MILLIS = 5_000L
        const val DEFAULT_TIMER_LABEL = "Timer"
    }
}
