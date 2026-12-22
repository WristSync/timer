package com.dev.wristsynctimer.ui.active

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.dev.wristsynctimer.R
import com.dev.wristsynctimer.shared.database.CustomSoundEntity
import com.dev.wristsynctimer.ui.TimerDisplayCalculator
import com.dev.wristsynctimer.ui.components.DurationPicker
import com.dev.wristsynctimer.ui.components.SoundSelectorSection

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdHocTimerSheet(
    customSounds: List<CustomSoundEntity>,
    isImportingSound: Boolean,
    selectedSoundId: String?,
    onSelectedSoundChange: (String?) -> Unit,
    onImportSoundClick: () -> Unit,
    onStartTimer: (
        label: String,
        durationMs: Long,
        soundId: String?,
        saveAsPreset: Boolean,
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
    var hours by remember { mutableIntStateOf(0) }
    var minutes by remember { mutableIntStateOf(5) }
    var seconds by remember { mutableIntStateOf(0) }
    var label by remember { mutableStateOf("") }
    var saveAsPreset by rememberSaveable { mutableStateOf(false) }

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
                text = stringResource(R.string.sheet_ad_hoc_title),
                style = MaterialTheme.typography.headlineSmall,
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

            OutlinedTextField(
                value = label,
                onValueChange = { label = it },
                label = { Text(text = stringResource(R.string.field_label_optional)) },
                placeholder = { Text(text = stringResource(R.string.field_label_hint)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            SoundSelectorSection(
                sounds = customSounds,
                selectedSoundId = selectedSoundId,
                isImportingSound = isImportingSound,
                onSelectSound = onSelectedSoundChange,
                onImportClick = onImportSoundClick,
                previewingSoundId = previewingSoundId,
                onToggleSoundPreview = onToggleSoundPreview,
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .toggleable(
                        value = saveAsPreset,
                        role = Role.Switch,
                        onValueChange = { saveAsPreset = it },
                    )
                    .padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.field_save_as_preset_title),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = stringResource(R.string.field_save_as_preset_subtitle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Switch(
                    checked = saveAsPreset,
                    onCheckedChange = null,
                )
            }

            Button(
                onClick = { onStartTimer(label, durationMs, selectedSoundId, saveAsPreset) },
                enabled = durationMs > 0L,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_play_arrow),
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(text = stringResource(R.string.action_start_timer))
            }

            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}
