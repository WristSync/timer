package com.dev.wristsynctimer.ui.presets

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.dev.wristsynctimer.BuildConfig
import com.dev.wristsynctimer.R
import com.dev.wristsynctimer.shared.R as SharedR
import com.dev.wristsynctimer.shared.database.CustomSoundEntity
import com.dev.wristsynctimer.shared.database.TimerPresetEntity
import com.dev.wristsynctimer.shared.timer.TimerTimeFormatter
import com.dev.wristsynctimer.ui.PhoneTimerUiState
import com.dev.wristsynctimer.ui.TimerDisplayCalculator
import com.dev.wristsynctimer.ui.theme.WristSyncTimerTheme

@Composable
fun PresetsScreen(
    uiState: PhoneTimerUiState,
    onStartPreset: (TimerPresetEntity) -> Unit,
    onToggleFavorite: (TimerPresetEntity) -> Unit,
    onEditPreset: (TimerPresetEntity) -> Unit,
    onDeletePreset: (String) -> Unit,
    onCreatePresetClick: () -> Unit,
    onImportSoundClick: () -> Unit,
    onDeleteSound: (String) -> Unit,
    modifier: Modifier = Modifier,
    onToggleSoundPreview: (CustomSoundEntity) -> Unit = {},
    onStopSoundPreview: () -> Unit = {},
    versionName: String = BuildConfig.VERSION_NAME,
    versionCode: Int = BuildConfig.VERSION_CODE,
) {
    DisposableEffect(Unit) {
        onDispose { onStopSoundPreview() }
    }
    val soundsById = remember(uiState.customSounds) { uiState.soundsById }
    var presetPendingDelete by remember { mutableStateOf<TimerPresetEntity?>(null) }
    var soundPendingDelete by remember { mutableStateOf<CustomSoundEntity?>(null) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = 12.dp,
            bottom = 96.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (uiState.presets.isEmpty()) {
            item(key = "empty_presets") {
                EmptyPresetsCard(
                    onCreatePresetClick = onCreatePresetClick,
                    modifier = Modifier.padding(top = 24.dp, bottom = 8.dp),
                )
            }
        } else {
            items(
                items = uiState.presets,
                key = { it.presetId },
            ) { preset ->
                val soundName = preset.soundId?.let { soundsById[it]?.displayName }
                    ?: stringResource(R.string.sound_default_alarm)
                PresetCard(
                    preset = preset,
                    soundLabel = soundName,
                    onStart = { onStartPreset(preset) },
                    onToggleFavorite = { onToggleFavorite(preset) },
                    onEdit = { onEditPreset(preset) },
                    onDelete = { presetPendingDelete = preset },
                )
            }
        }

        item(key = "sounds_divider") {
            HorizontalDivider(modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
        }

        item(key = "custom_sounds_header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.section_custom_sounds),
                    style = MaterialTheme.typography.titleLarge,
                )
                OutlinedButton(
                    onClick = onImportSoundClick,
                    enabled = !uiState.isImportingSound,
                ) {
                    if (uiState.isImportingSound) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(text = stringResource(R.string.importing_sound))
                    } else {
                        Icon(
                            painter = painterResource(R.drawable.ic_audio_file),
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(text = stringResource(R.string.action_import_mp3))
                    }
                }
            }
        }

        if (uiState.customSounds.isEmpty()) {
            item(key = "empty_custom_sounds") {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = stringResource(R.string.empty_custom_sounds),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
        } else {
            items(
                items = uiState.customSounds,
                key = { "sound_${it.soundId}" },
            ) { sound ->
                val presetCount = TimerDisplayCalculator.countPresetsUsingSound(
                    soundId = sound.soundId,
                    presets = uiState.presets,
                )
                val activeTimerCount = TimerDisplayCalculator.countActiveTimersUsingSound(
                    soundId = sound.soundId,
                    activeTimers = uiState.activeTimers,
                )
                val canDelete = TimerDisplayCalculator.isSoundDeletable(
                    soundId = sound.soundId,
                    presets = uiState.presets,
                    activeTimers = uiState.activeTimers,
                )
                CustomSoundCard(
                    sound = sound,
                    presetUsageCount = presetCount,
                    activeTimerUsageCount = activeTimerCount,
                    canDelete = canDelete,
                    isPreviewing = uiState.previewingSoundId == sound.soundId,
                    onTogglePreview = { onToggleSoundPreview(sound) },
                    onDeleteClick = { soundPendingDelete = sound },
                )
            }
        }

        item(key = "app_version_footer") {
            Text(
                text = stringResource(
                    R.string.app_version_footer_format,
                    stringResource(R.string.app_name),
                    versionName,
                    versionCode,
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp, bottom = 4.dp),
            )
        }
    }

    presetPendingDelete?.let { preset ->
        val displayLabel = preset.label.ifBlank {
            stringResource(SharedR.string.timer_default_label)
        }
        AlertDialog(
            onDismissRequest = { presetPendingDelete = null },
            title = { Text(text = stringResource(R.string.delete_preset_title)) },
            text = {
                Text(text = stringResource(R.string.delete_preset_message, displayLabel))
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeletePreset(preset.presetId)
                        presetPendingDelete = null
                    },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                ) {
                    Text(text = stringResource(R.string.action_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { presetPendingDelete = null }) {
                    Text(text = stringResource(R.string.action_cancel))
                }
            },
        )
    }

    soundPendingDelete?.let { sound ->
        AlertDialog(
            onDismissRequest = { soundPendingDelete = null },
            title = { Text(text = stringResource(R.string.delete_sound_title)) },
            text = {
                Text(text = stringResource(R.string.delete_sound_message, sound.displayName))
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteSound(sound.soundId)
                        soundPendingDelete = null
                    },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                ) {
                    Text(text = stringResource(R.string.action_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { soundPendingDelete = null }) {
                    Text(text = stringResource(R.string.action_cancel))
                }
            },
        )
    }
}

@Composable
private fun PresetCard(
    preset: TimerPresetEntity,
    soundLabel: String,
    onStart: () -> Unit,
    onToggleFavorite: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val displayLabel = preset.label.ifBlank { stringResource(SharedR.string.timer_default_label) }

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, top = 12.dp, end = 8.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = displayLabel,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${TimerTimeFormatter.formatDuration(preset.durationMs)} • $soundLabel",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                IconButton(onClick = onToggleFavorite) {
                    Icon(
                        painter = painterResource(
                            if (preset.isFavorite) {
                                R.drawable.ic_star_filled
                            } else {
                                R.drawable.ic_star_outline
                            },
                        ),
                        contentDescription = stringResource(
                            if (preset.isFavorite) {
                                R.string.cd_favorite_remove
                            } else {
                                R.string.cd_favorite_add
                            },
                        ),
                        tint = if (preset.isFavorite) {
                            MaterialTheme.colorScheme.tertiary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }

                FilledTonalIconButton(onClick = onStart) {
                    Icon(
                        painter = painterResource(R.drawable.ic_play_arrow),
                        contentDescription = stringResource(R.string.action_start),
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onEdit) {
                    Icon(
                        painter = painterResource(R.drawable.ic_edit),
                        contentDescription = stringResource(R.string.cd_edit_preset),
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(text = stringResource(R.string.action_edit))
                }
                TextButton(
                    onClick = onDelete,
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_delete),
                        contentDescription = stringResource(R.string.cd_delete_preset),
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(text = stringResource(R.string.action_delete))
                }
            }
        }
    }
}

@Composable
private fun CustomSoundCard(
    sound: CustomSoundEntity,
    presetUsageCount: Int,
    activeTimerUsageCount: Int,
    canDelete: Boolean,
    isPreviewing: Boolean,
    onTogglePreview: () -> Unit,
    onDeleteClick: () -> Unit,
) {
    val usageParts = buildList {
        if (presetUsageCount > 0) {
            add(
                pluralStringResource(
                    R.plurals.sound_usage_presets,
                    presetUsageCount,
                    presetUsageCount,
                ),
            )
        }
        if (activeTimerUsageCount > 0) {
            add(stringResource(R.string.sound_usage_active_timer))
        }
    }
    val usageText = if (usageParts.isEmpty()) {
        stringResource(R.string.sound_usage_unused)
    } else {
        usageParts.joinToString(separator = " • ")
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, top = 10.dp, end = 8.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_music_note),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp),
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = sound.displayName,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = usageText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(onClick = onTogglePreview) {
                Icon(
                    painter = painterResource(
                        if (isPreviewing) R.drawable.ic_pause else R.drawable.ic_play_arrow,
                    ),
                    contentDescription = stringResource(
                        if (isPreviewing) {
                            R.string.cd_pause_sound_preview
                        } else {
                            R.string.cd_play_sound_preview
                        },
                    ),
                    tint = if (isPreviewing) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
            IconButton(
                onClick = onDeleteClick,
                enabled = canDelete,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_delete),
                    contentDescription = stringResource(R.string.cd_delete_sound),
                    tint = if (canDelete) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.3f)
                    },
                )
            }
        }
    }
}

@Composable
private fun EmptyPresetsCard(
    onCreatePresetClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.size(64.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    painter = painterResource(R.drawable.ic_nav_presets),
                    contentDescription = null,
                    modifier = Modifier.size(32.dp),
                )
            }
        }
        Text(
            text = stringResource(R.string.empty_presets_title),
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
        )
        Text(
            text = stringResource(R.string.empty_presets_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(2.dp))
        Button(onClick = onCreatePresetClick) {
            Icon(
                painter = painterResource(R.drawable.ic_add),
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(text = stringResource(R.string.action_new_preset))
        }
    }
}

private fun samplePresetsState(): PhoneTimerUiState {
    val soundUsed = CustomSoundEntity(
        soundId = "s1",
        displayName = "Morning Bell",
        localFileName = "s1.mp3",
        sha256 = "aaa",
        updatedAtEpochMs = 1L,
    )
    val soundUnused = CustomSoundEntity(
        soundId = "s2",
        displayName = "Soft Gong",
        localFileName = "s2.mp3",
        sha256 = "bbb",
        updatedAtEpochMs = 2L,
    )
    return PhoneTimerUiState(
        isLoaded = true,
        customSounds = listOf(soundUsed, soundUnused),
        presets = listOf(
            TimerPresetEntity(
                presetId = "p1",
                label = "Laundry",
                durationMs = 45 * 60_000L,
                soundId = "s1",
                isFavorite = true,
                updatedAtEpochMs = 1L,
            ),
            TimerPresetEntity(
                presetId = "p2",
                label = "Laundry",
                durationMs = 60 * 60_000L,
                soundId = null,
                isFavorite = false,
                updatedAtEpochMs = 2L,
            ),
        ),
    )
}

@Preview(name = "Presets (Light)", showBackground = true)
@Composable
private fun PresetsLightPreview() {
    WristSyncTimerTheme(darkTheme = false, dynamicColor = false) {
        Surface {
            PresetsScreen(
                uiState = samplePresetsState(),
                onStartPreset = {},
                onToggleFavorite = {},
                onEditPreset = {},
                onDeletePreset = {},
                onCreatePresetClick = {},
                onImportSoundClick = {},
                onDeleteSound = {},
            )
        }
    }
}

@Preview(name = "Presets (Dark)", showBackground = true)
@Composable
private fun PresetsDarkPreview() {
    WristSyncTimerTheme(darkTheme = true, dynamicColor = false) {
        Surface {
            PresetsScreen(
                uiState = samplePresetsState(),
                onStartPreset = {},
                onToggleFavorite = {},
                onEditPreset = {},
                onDeletePreset = {},
                onCreatePresetClick = {},
                onImportSoundClick = {},
                onDeleteSound = {},
            )
        }
    }
}
