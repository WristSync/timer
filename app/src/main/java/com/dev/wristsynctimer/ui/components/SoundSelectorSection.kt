package com.dev.wristsynctimer.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dev.wristsynctimer.R
import com.dev.wristsynctimer.shared.database.CustomSoundEntity

@Composable
fun SoundSelectorSection(
    sounds: List<CustomSoundEntity>,
    selectedSoundId: String?,
    isImportingSound: Boolean,
    onSelectSound: (String?) -> Unit,
    onImportClick: () -> Unit,
    modifier: Modifier = Modifier,
    previewingSoundId: String? = null,
    onToggleSoundPreview: (CustomSoundEntity) -> Unit = {},
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.section_sound),
                style = MaterialTheme.typography.titleMedium,
            )
            OutlinedButton(
                onClick = onImportClick,
                enabled = !isImportingSound,
            ) {
                if (isImportingSound) {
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

        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                SoundRadioRow(
                    title = stringResource(R.string.sound_default_alarm),
                    selected = selectedSoundId == null,
                    onClick = { onSelectSound(null) },
                )
                for (sound in sounds) {
                    SoundRadioRow(
                        title = sound.displayName,
                        selected = selectedSoundId == sound.soundId,
                        isPreviewing = previewingSoundId == sound.soundId,
                        onTogglePreview = { onToggleSoundPreview(sound) },
                        onClick = { onSelectSound(sound.soundId) },
                    )
                }
            }
        }
    }
}

@Composable
private fun SoundRadioRow(
    title: String,
    selected: Boolean,
    onClick: () -> Unit,
    isPreviewing: Boolean = false,
    onTogglePreview: (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(role = Role.RadioButton, onClick = onClick)
            .padding(
                start = 12.dp,
                end = if (onTogglePreview != null) 4.dp else 12.dp,
                top = if (onTogglePreview != null) 2.dp else 10.dp,
                bottom = if (onTogglePreview != null) 2.dp else 10.dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(
            selected = selected,
            onClick = null,
        )
        Spacer(modifier = Modifier.width(12.dp))
        Icon(
            painter = painterResource(R.drawable.ic_music_note),
            contentDescription = null,
            tint = if (selected) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            modifier = Modifier.size(18.dp),
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (onTogglePreview != null) {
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
        }
    }
}
