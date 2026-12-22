package com.dev.wristsynctimer.ui.presets

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dev.wristsynctimer.R
import com.dev.wristsynctimer.shared.database.CustomSoundEntity
import com.dev.wristsynctimer.shared.database.TimerPresetEntity
import com.dev.wristsynctimer.ui.TimerDisplayCalculator
import com.dev.wristsynctimer.ui.components.DurationPicker
import com.dev.wristsynctimer.ui.components.SoundSelectorSection

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PresetEditorSheet(
    editingPreset: TimerPresetEntity?,
    customSounds: List<CustomSoundEntity>,
    isImportingSound: Boolean,
    selectedSoundId: String?,
    onSelectedSoundChange: (String?) -> Unit,
    onImportSoundClick: () -> Unit,
    onSave: (
        existingPresetId: String?,
        label: String,
        durationMs: Long,
        isFavorite: Boolean,
        soundId: String?,
    ) -> Unit,
    onDismiss: () -> Unit,
    previewingSoundId: String? = null,
    onToggleSoundPreview: (CustomSoundEntity) -> Unit = {},
    onStopSoundPreview: () -> Unit = {},
) {
    DisposableEffect(Unit) {
        onDispose { onStopSoundPreview() }
    }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val initialParts = remember(editingPreset) {
        TimerDisplayCalculator.splitDurationMs(editingPreset?.durationMs ?: DEFAULT_PRESET_DURATION_MS)
    }

    var label by remember(editingPreset) { mutableStateOf(editingPreset?.label.orEmpty()) }
    var hours by remember(editingPreset) { mutableIntStateOf(initialParts.hours) }
    var minutes by remember(editingPreset) { mutableIntStateOf(initialParts.minutes) }
    var seconds by remember(editingPreset) { mutableIntStateOf(initialParts.seconds) }
    var isFavorite by remember(editingPreset) { mutableStateOf(editingPreset?.isFavorite ?: false) }

    val durationMs = TimerDisplayCalculator.toDurationMs(hours, minutes, seconds)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .imePadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                text = stringResource(
                    if (editingPreset == null) {
                        R.string.sheet_preset_create_title
                    } else {
                        R.string.sheet_preset_edit_title
                    },
                ),
                style = MaterialTheme.typography.headlineSmall,
            )

            OutlinedTextField(
                value = label,
                onValueChange = { label = it },
                label = { Text(text = stringResource(R.string.field_label)) },
                placeholder = { Text(text = stringResource(R.string.field_label_hint)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            DurationPicker(
                hours = hours,
                minutes = minutes,
                seconds = seconds,
                onDurationChanged = { h, m, s ->
                    hours = h
                    minutes = m
                    seconds = s
                },
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.field_favorite_title),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = stringResource(R.string.field_favorite_subtitle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = isFavorite,
                    onCheckedChange = { isFavorite = it },
                )
            }

            SoundSelectorSection(
                sounds = customSounds,
                selectedSoundId = selectedSoundId,
                isImportingSound = isImportingSound,
                onSelectSound = onSelectedSoundChange,
                onImportClick = onImportSoundClick,
                previewingSoundId = previewingSoundId,
                onToggleSoundPreview = onToggleSoundPreview,
            )

            Button(
                onClick = {
                    onSave(
                        editingPreset?.presetId,
                        label,
                        durationMs,
                        isFavorite,
                        selectedSoundId,
                    )
                },
                enabled = durationMs > 0L,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
            ) {
                Text(text = stringResource(R.string.action_save))
            }

            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

private const val DEFAULT_PRESET_DURATION_MS = 5 * 60_000L
