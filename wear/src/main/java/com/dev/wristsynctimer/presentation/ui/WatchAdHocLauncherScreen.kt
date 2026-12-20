package com.dev.wristsynctimer.presentation.ui

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberOverscrollEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalScrollCaptureInProgress
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.ButtonGroup
import androidx.wear.compose.material3.EdgeButton
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.ListHeaderDefaults
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.PickerGroup
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.ScrollIndicator
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.SwipeToDismissBox
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.lazy.rememberTransformationSpec
import androidx.wear.compose.material3.lazy.transformedHeight
import androidx.wear.compose.material3.rememberPickerState
import com.dev.wristsynctimer.R
import com.dev.wristsynctimer.presentation.WatchDurationCalculator
import java.util.Locale

private const val DEFAULT_PICKER_MINUTES = 5

@Composable
fun WatchAdHocLauncherScreen(
    onStartQuickDuration: (Long) -> Unit,
    onOpenCustomPicker: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    SwipeToDismissBox(
        onDismissed = onDismiss,
        modifier = modifier.fillMaxSize(),
    ) { isBackground ->
        if (!isBackground) {
            val listState = rememberTransformingLazyColumnState()
            val transformationSpec = rememberTransformationSpec()
            val isScrollCaptureInProgress = LocalScrollCaptureInProgress.current
            val quickRows = remember { WatchDurationCalculator.QUICK_DURATIONS_MS.chunked(3) }

            ScreenScaffold(
                scrollState = listState,
                scrollIndicator = if (isScrollCaptureInProgress) {
                    null
                } else {
                    { ScrollIndicator(listState) }
                },
                edgeButton = {
                    EdgeButton(
                        onClick = onOpenCustomPicker,
                        modifier = Modifier.scrollable(
                            state = listState,
                            orientation = Orientation.Vertical,
                            reverseDirection = true,
                            overscrollEffect = rememberOverscrollEffect(),
                        ),
                    ) {
                        Text(
                            text = stringResource(R.string.watch_action_custom),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
            ) { contentPadding ->
                TransformingLazyColumn(
                    state = listState,
                    contentPadding = contentPadding,
                    modifier = Modifier.fillMaxSize(),
                ) {
                    item(key = "quick_header") {
                        ListHeader(
                            modifier = Modifier
                                .fillMaxWidth()
                                .transformedHeight(this, transformationSpec)
                                .minimumVerticalContentPadding(
                                    ListHeaderDefaults.minimumTopListContentPadding,
                                ),
                            transformation = SurfaceTransformation(transformationSpec),
                        ) {
                            Text(
                                text = stringResource(R.string.watch_quick_timer_title),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    quickRows.forEachIndexed { rowIndex, rowDurations ->
                        item(key = "quick_row_$rowIndex") {
                            ButtonGroup(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .transformedHeight(this, transformationSpec),
                            ) {
                                rowDurations.forEach { durationMs ->
                                    val minutes = (durationMs / 60_000L).toInt()
                                    val interactionSource = remember { MutableInteractionSource() }
                                    FilledTonalButton(
                                        onClick = { onStartQuickDuration(durationMs) },
                                        modifier = Modifier
                                            .weight(1f)
                                            .animateWidth(interactionSource),
                                        interactionSource = interactionSource,
                                        contentPadding = ButtonDefaults.ContentPadding,
                                    ) {
                                        Box(
                                            modifier = Modifier.fillMaxWidth(),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text(
                                                text = stringResource(
                                                    R.string.watch_quick_duration_minutes_format,
                                                    minutes,
                                                ),
                                                maxLines = 1,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    item(key = "quick_custom_button") {
                        Button(
                            onClick = onOpenCustomPicker,
                            label = {
                                Text(
                                    text = stringResource(R.string.watch_custom_duration_title),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            icon = {
                                Icon(
                                    painter = painterResource(R.drawable.ic_add),
                                    contentDescription = null,
                                    modifier = Modifier.size(ButtonDefaults.IconSize),
                                )
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .transformedHeight(this, transformationSpec)
                                .minimumVerticalContentPadding(
                                    ButtonDefaults.minimumVerticalListContentPadding,
                                ),
                            transformation = SurfaceTransformation(transformationSpec),
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun WatchCustomDurationPickerScreen(
    onStartDuration: (Long) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    SwipeToDismissBox(
        onDismissed = onDismiss,
        modifier = modifier.fillMaxSize(),
    ) { isBackground ->
        if (!isBackground) {
            var selectedPickerIndex by remember { mutableIntStateOf(1) }
            val hoursState = rememberPickerState(
                initialNumberOfOptions = WatchDurationCalculator.MAX_HOURS + 1,
                initiallySelectedIndex = 0,
            )
            val minutesState = rememberPickerState(
                initialNumberOfOptions = WatchDurationCalculator.MAX_MINUTES_OR_SECONDS + 1,
                initiallySelectedIndex = DEFAULT_PICKER_MINUTES,
            )
            val secondsState = rememberPickerState(
                initialNumberOfOptions = WatchDurationCalculator.MAX_MINUTES_OR_SECONDS + 1,
                initiallySelectedIndex = 0,
            )

            val selectedState = when (selectedPickerIndex) {
                0 -> hoursState
                1 -> minutesState
                else -> secondsState
            }
            val selectedDurationMs by remember {
                derivedStateOf {
                    WatchDurationCalculator.toDurationMs(
                        hours = hoursState.selectedOptionIndex,
                        minutes = minutesState.selectedOptionIndex,
                        seconds = secondsState.selectedOptionIndex,
                    )
                }
            }
            val selectedLabelRes = when (selectedPickerIndex) {
                0 -> R.string.watch_picker_hours
                1 -> R.string.watch_picker_minutes
                else -> R.string.watch_picker_seconds
            }

            ScreenScaffold { contentPadding ->
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(top = contentPadding.calculateTopPadding()),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text(
                            text = stringResource(selectedLabelRes),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        PickerGroup(
                            selectedPickerState = selectedState,
                            autoCenter = true,
                        ) {
                        PickerGroupItem(
                            pickerState = hoursState,
                            selected = selectedPickerIndex == 0,
                            onSelected = { selectedPickerIndex = 0 },
                            option = { optionIndex, selected ->
                                Text(
                                    text = String.format(Locale.US, "%02d", optionIndex),
                                    style = MaterialTheme.typography.numeralMedium,
                                    color = if (selected) {
                                        MaterialTheme.colorScheme.onSurface
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                )
                            },
                            contentDescription = {
                                String.format(Locale.US, "%02d hours", hoursState.selectedOptionIndex)
                            },
                            modifier = Modifier.size(width = 56.dp, height = 88.dp),
                        )
                        PickerGroupItem(
                            pickerState = minutesState,
                            selected = selectedPickerIndex == 1,
                            onSelected = { selectedPickerIndex = 1 },
                            option = { optionIndex, selected ->
                                Text(
                                    text = String.format(Locale.US, "%02d", optionIndex),
                                    style = MaterialTheme.typography.numeralMedium,
                                    color = if (selected) {
                                        MaterialTheme.colorScheme.onSurface
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                )
                            },
                            contentDescription = {
                                String.format(Locale.US, "%02d minutes", minutesState.selectedOptionIndex)
                            },
                            modifier = Modifier.size(width = 56.dp, height = 88.dp),
                        )
                        PickerGroupItem(
                            pickerState = secondsState,
                            selected = selectedPickerIndex == 2,
                            onSelected = { selectedPickerIndex = 2 },
                            option = { optionIndex, selected ->
                                Text(
                                    text = String.format(Locale.US, "%02d", optionIndex),
                                    style = MaterialTheme.typography.numeralMedium,
                                    color = if (selected) {
                                        MaterialTheme.colorScheme.onSurface
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                )
                            },
                            contentDescription = {
                                String.format(Locale.US, "%02d seconds", secondsState.selectedOptionIndex)
                            },
                            modifier = Modifier.size(width = 56.dp, height = 88.dp),
                        )
                    }
                    }
                    EdgeButton(
                        enabled = selectedDurationMs > 0L,
                        onClick = { onStartDuration(selectedDurationMs) },
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_check),
                            contentDescription = stringResource(R.string.watch_action_start),
                        )
                    }
                }
            }
        }
    }
}
