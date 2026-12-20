package com.dev.wristsynctimer.presentation.ui

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberOverscrollEffect
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalScrollCaptureInProgress
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.EdgeButton
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.ListHeaderDefaults
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.ScrollIndicator
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.lazy.rememberTransformationSpec
import androidx.wear.compose.material3.lazy.transformedHeight
import com.dev.wristsynctimer.R
import com.dev.wristsynctimer.shared.R as SharedR
import com.dev.wristsynctimer.shared.database.TimerPresetEntity
import com.dev.wristsynctimer.shared.timer.TimerTimeFormatter

/**
 * Strictly read-only viewer for phone-synced timer presets with one-tap Start.
 * No editing, renaming, deleting, favorite toggling, or sound picking is exposed on `:wear`.
 */
@Composable
fun WatchPresetsPage(
    presets: List<TimerPresetEntity>,
    onStartPreset: (TimerPresetEntity) -> Unit,
    onOpenNewTimer: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberTransformingLazyColumnState()
    val transformationSpec = rememberTransformationSpec()
    val isScrollCaptureInProgress = LocalScrollCaptureInProgress.current

    ScreenScaffold(
        modifier = modifier,
        scrollState = listState,
        scrollIndicator = if (isScrollCaptureInProgress) {
            null
        } else {
            { ScrollIndicator(listState) }
        },
        edgeButton = {
            EdgeButton(
                onClick = onOpenNewTimer,
                modifier = Modifier.scrollable(
                    state = listState,
                    orientation = Orientation.Vertical,
                    reverseDirection = true,
                    overscrollEffect = rememberOverscrollEffect(),
                ),
            ) {
                Text(
                    text = stringResource(R.string.watch_new_timer),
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
            item(key = "presets_header") {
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
                        text = stringResource(R.string.watch_presets_title),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (presets.isEmpty()) {
                item(key = "presets_empty") {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp, horizontal = 8.dp)
                            .transformedHeight(this, transformationSpec),
                    ) {
                        Text(
                            text = stringResource(R.string.watch_no_saved_presets),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            textAlign = TextAlign.Center,
                        )
                        Text(
                            text = stringResource(R.string.watch_create_presets_on_phone),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            } else {
                items(
                    items = presets,
                    key = { it.presetId },
                ) { preset ->
                    val label = preset.label.ifBlank {
                        stringResource(SharedR.string.timer_default_label)
                    }
                    val formattedDuration = TimerTimeFormatter.formatDuration(preset.durationMs)
                    val startCd = stringResource(
                        R.string.watch_preset_start_cd,
                        label,
                        formattedDuration,
                    )
                    FilledTonalButton(
                        onClick = { onStartPreset(preset) },
                        label = {
                            Text(
                                text = label,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        secondaryLabel = {
                            Text(
                                text = formattedDuration,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        icon = {
                            Icon(
                                painter = painterResource(
                                    if (preset.isFavorite) {
                                        R.drawable.ic_star_filled
                                    } else {
                                        R.drawable.ic_play_arrow
                                    },
                                ),
                                contentDescription = if (preset.isFavorite) {
                                    stringResource(R.string.watch_favorite_cd)
                                } else {
                                    null
                                },
                                tint = if (preset.isFavorite) {
                                    MaterialTheme.colorScheme.tertiary
                                } else {
                                    MaterialTheme.colorScheme.primary
                                },
                                modifier = Modifier.size(ButtonDefaults.IconSize),
                            )
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .transformedHeight(this, transformationSpec)
                            .minimumVerticalContentPadding(
                                ButtonDefaults.minimumVerticalListContentPadding,
                            )
                            .semantics { contentDescription = startCd },
                        transformation = SurfaceTransformation(transformationSpec),
                    )
                }
            }
        }
    }
}
