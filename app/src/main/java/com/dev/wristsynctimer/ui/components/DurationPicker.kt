package com.dev.wristsynctimer.ui.components

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.dev.wristsynctimer.R
import com.dev.wristsynctimer.ui.TimerDisplayCalculator
import java.util.Locale

private data class QuickDurationPreset(
    val labelResId: Int,
    val minutes: Int,
)

private val QuickDurationPresets = listOf(
    QuickDurationPreset(R.string.quick_duration_1m, 1),
    QuickDurationPreset(R.string.quick_duration_3m, 3),
    QuickDurationPreset(R.string.quick_duration_5m, 5),
    QuickDurationPreset(R.string.quick_duration_10m, 10),
    QuickDurationPreset(R.string.quick_duration_15m, 15),
    QuickDurationPreset(R.string.quick_duration_30m, 30),
)

@Composable
fun DurationPicker(
    hours: Int,
    minutes: Int,
    seconds: Int,
    onDurationChanged: (hours: Int, minutes: Int, seconds: Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val totalMs = TimerDisplayCalculator.toDurationMs(hours, minutes, seconds)

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DurationUnitColumn(
                label = stringResource(R.string.duration_hours),
                value = hours,
                maxValue = TimerDisplayCalculator.MAX_HOURS,
                onValueChange = { updated ->
                    onDurationChanged(
                        TimerDisplayCalculator.clampHours(updated),
                        minutes,
                        seconds,
                    )
                },
                modifier = Modifier.weight(1f),
            )
            DurationUnitColumn(
                label = stringResource(R.string.duration_minutes),
                value = minutes,
                maxValue = TimerDisplayCalculator.MAX_MINUTES_OR_SECONDS,
                onValueChange = { updated ->
                    onDurationChanged(
                        hours,
                        TimerDisplayCalculator.clampMinutesOrSeconds(updated),
                        seconds,
                    )
                },
                modifier = Modifier.weight(1f),
            )
            DurationUnitColumn(
                label = stringResource(R.string.duration_seconds),
                value = seconds,
                maxValue = TimerDisplayCalculator.MAX_MINUTES_OR_SECONDS,
                onValueChange = { updated ->
                    onDurationChanged(
                        hours,
                        minutes,
                        TimerDisplayCalculator.clampMinutesOrSeconds(updated),
                    )
                },
                modifier = Modifier.weight(1f),
            )
        }

        if (totalMs <= 0L) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.duration_error_zero),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            for (preset in QuickDurationPresets) {
                SuggestionChip(
                    onClick = { onDurationChanged(0, preset.minutes, 0) },
                    label = { Text(text = stringResource(preset.labelResId)) },
                )
            }
        }
    }
}

@Composable
private fun DurationUnitColumn(
    label: String,
    value: Int,
    maxValue: Int,
    onValueChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    var textValue by remember { mutableStateOf(formatTwoDigits(value)) }

    LaunchedEffect(value) {
        val parsed = textValue.toIntOrNull()
        if (parsed != value && !(textValue.isEmpty() && value == 0)) {
            textValue = formatTwoDigits(value)
        }
    }

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FilledTonalIconButton(
            onClick = {
                val next = if (value >= maxValue) 0 else value + 1
                textValue = formatTwoDigits(next)
                onValueChange(next)
            },
            modifier = Modifier.size(40.dp),
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_add),
                contentDescription = stringResource(R.string.cd_increment_unit, label),
                modifier = Modifier.size(20.dp),
            )
        }
        OutlinedTextField(
            value = textValue,
            onValueChange = { raw ->
                val digitsOnly = raw.filter(Char::isDigit).take(2)
                if (digitsOnly.isEmpty()) {
                    textValue = ""
                    onValueChange(0)
                } else {
                    val clamped = digitsOnly.toInt().coerceIn(0, maxValue)
                    textValue = clamped.toString()
                    onValueChange(clamped)
                }
            },
            singleLine = true,
            textStyle = MaterialTheme.typography.titleLarge.copy(
                textAlign = TextAlign.Center,
                fontFeatureSettings = "tnum",
            ),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth(),
        )
        FilledTonalIconButton(
            onClick = {
                val next = if (value <= 0) maxValue else value - 1
                textValue = formatTwoDigits(next)
                onValueChange(next)
            },
            modifier = Modifier.size(40.dp),
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_remove),
                contentDescription = stringResource(R.string.cd_decrement_unit, label),
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

private fun formatTwoDigits(value: Int): String = String.format(Locale.US, "%02d", value)
