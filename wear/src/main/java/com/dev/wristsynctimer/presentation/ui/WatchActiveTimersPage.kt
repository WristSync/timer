package com.dev.wristsynctimer.presentation.ui

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberOverscrollEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalScrollCaptureInProgress
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.ButtonGroup
import androidx.wear.compose.material3.Card
import androidx.wear.compose.material3.CardDefaults
import androidx.wear.compose.material3.EdgeButton
import androidx.wear.compose.material3.FilledIconButton
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.FilledTonalIconButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.IconButtonDefaults
import androidx.wear.compose.material3.LinearProgressIndicator
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.ListHeaderDefaults
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.ScrollIndicator
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.lazy.rememberTransformationSpec
import androidx.wear.compose.material3.lazy.transformedHeight
import com.dev.wristsynctimer.BuildConfig
import com.dev.wristsynctimer.R
import com.dev.wristsynctimer.presentation.WatchDurationCalculator
import com.dev.wristsynctimer.presentation.WatchTimerUiState
import com.dev.wristsynctimer.shared.R as SharedR
import com.dev.wristsynctimer.shared.database.ActiveTimerEntity
import com.dev.wristsynctimer.shared.model.TimerStatus
import com.dev.wristsynctimer.shared.timer.TimerTimeFormatter
import kotlinx.coroutines.delay

private const val WATCH_TICK_INTERVAL_MS = 250L
private const val WATCH_FOREGROUND_EXPIRY_GRACE_MS = 500L

@Composable
fun WatchActiveTimersPage(
    uiState: WatchTimerUiState,
    onPauseTimer: (String) -> Unit,
    onResumeTimer: (String) -> Unit,
    onRestartTimer: (String) -> Unit,
    onDismissTimer: (ActiveTimerEntity) -> Unit,
    onForegroundTimerExpired: (String) -> Unit,
    onOpenNewTimer: () -> Unit,
    onBrowsePresets: () -> Unit,
    onRequestNotifications: () -> Unit,
    onOpenFullScreenIntentSettings: () -> Unit,
    modifier: Modifier = Modifier,
    versionName: String = BuildConfig.VERSION_NAME,
    versionCode: Int = BuildConfig.VERSION_CODE,
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    var nowEpochMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val expiredNotifiedIds = remember { mutableSetOf<String>() }

    LaunchedEffect(uiState.hasRunningTimers, lifecycleOwner) {
        nowEpochMs = System.currentTimeMillis()
        if (!uiState.hasRunningTimers) return@LaunchedEffect
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                nowEpochMs = System.currentTimeMillis()
                delay(WATCH_TICK_INTERVAL_MS)
            }
        }
    }

    LaunchedEffect(uiState.activeTimers, nowEpochMs) {
        val runningIds = uiState.activeTimers
            .asSequence()
            .filter { it.status == TimerStatus.RUNNING }
            .map { it.timerId }
            .toSet()
        expiredNotifiedIds.retainAll(runningIds)

        for (timer in uiState.activeTimers) {
            val endTime = timer.endTimeEpochMs
            if (timer.status == TimerStatus.RUNNING &&
                endTime != null &&
                nowEpochMs >= endTime + WATCH_FOREGROUND_EXPIRY_GRACE_MS &&
                expiredNotifiedIds.add(timer.timerId)
            ) {
                onForegroundTimerExpired(timer.timerId)
            }
        }
    }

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
            item(key = "active_header") {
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
                        text = stringResource(R.string.watch_active_timers_title),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (uiState.permissionStatus.needsPostNotifications) {
                item(key = "notifications_permission_prompt") {
                    FilledTonalButton(
                        onClick = onRequestNotifications,
                        label = {
                            Text(
                                text = stringResource(R.string.watch_allow_notifications),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        secondaryLabel = {
                            Text(
                                text = stringResource(R.string.watch_allow_notifications_desc),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        icon = {
                            Icon(
                                painter = painterResource(R.drawable.ic_notifications_active),
                                contentDescription = null,
                                modifier = Modifier.size(ButtonDefaults.IconSize),
                            )
                        },
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                        ),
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

            if (uiState.permissionStatus.needsFullScreenIntentSettings) {
                item(key = "full_screen_intent_permission_prompt") {
                    FilledTonalButton(
                        onClick = onOpenFullScreenIntentSettings,
                        label = {
                            Text(
                                text = stringResource(R.string.watch_allow_full_screen_alerts),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        secondaryLabel = {
                            Text(
                                text = stringResource(R.string.watch_allow_full_screen_alerts_desc),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        icon = {
                            Icon(
                                painter = painterResource(R.drawable.ic_notifications_active),
                                contentDescription = null,
                                modifier = Modifier.size(ButtonDefaults.IconSize),
                            )
                        },
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                        ),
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

            if (uiState.activeTimers.isEmpty()) {
                item(key = "active_empty") {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp)
                            .transformedHeight(this, transformationSpec),
                    ) {
                        Text(
                            text = stringResource(R.string.watch_no_active_timers),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                        FilledTonalButton(
                            onClick = onBrowsePresets,
                            label = {
                                Text(
                                    text = stringResource(R.string.watch_browse_presets),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            } else {
                items(
                    items = uiState.activeTimers,
                    key = { it.timerId },
                ) { timer ->
                    ActiveTimerCard(
                        timer = timer,
                        nowEpochMs = nowEpochMs,
                        onPause = { onPauseTimer(timer.timerId) },
                        onResume = { onResumeTimer(timer.timerId) },
                        onRestart = { onRestartTimer(timer.timerId) },
                        onDismiss = { onDismissTimer(timer) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .transformedHeight(this, transformationSpec)
                            .minimumVerticalContentPadding(
                                CardDefaults.minimumVerticalListContentPadding,
                            ),
                        transformation = SurfaceTransformation(transformationSpec),
                    )
                }
            }

            item(key = "app_version_footer") {
                Text(
                    text = stringResource(
                        R.string.watch_version_footer_format,
                        versionName,
                        versionCode,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp, bottom = 4.dp)
                        .transformedHeight(this, transformationSpec),
                )
            }
        }
    }
}

@Composable
private fun ActiveTimerCard(
    timer: ActiveTimerEntity,
    nowEpochMs: Long,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onRestart: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    transformation: SurfaceTransformation? = null,
) {
    val label = timer.label.ifBlank { stringResource(SharedR.string.timer_default_label) }
    val remainingMs = WatchDurationCalculator.computeRemainingMs(timer, nowEpochMs)
    val progress = WatchDurationCalculator.computeProgress(timer, nowEpochMs)
    val formattedRemaining = TimerTimeFormatter.formatDuration(remainingMs)
    val isRinging = timer.status == TimerStatus.RINGING
    val isPaused = timer.status == TimerStatus.PAUSED

    val containerColor = when {
        isRinging -> MaterialTheme.colorScheme.errorContainer
        timer.status == TimerStatus.RUNNING -> MaterialTheme.colorScheme.surfaceContainerHigh
        else -> MaterialTheme.colorScheme.surfaceContainer
    }
    val contentColor = if (isRinging) {
        MaterialTheme.colorScheme.onErrorContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }

    Card(
        onClick = {
            when (timer.status) {
                TimerStatus.RUNNING -> onPause()
                TimerStatus.PAUSED -> onResume()
                TimerStatus.RINGING -> onDismiss()
                TimerStatus.DISMISSED,
                TimerStatus.CANCELLED,
                -> Unit
            }
        },
        colors = CardDefaults.cardColors(
            containerColor = containerColor,
            contentColor = contentColor,
        ),
        transformation = transformation,
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.titleSmall,
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )

            Text(
                text = formattedRemaining,
                style = MaterialTheme.typography.numeralMedium,
                color = if (isRinging) {
                    MaterialTheme.colorScheme.onErrorContainer
                } else {
                    MaterialTheme.colorScheme.primary
                },
                maxLines = 1,
                textAlign = TextAlign.Center,
            )

            if (isPaused || isRinging) {
                Text(
                    text = stringResource(
                        if (isRinging) SharedR.string.timer_status_ringing else R.string.watch_status_paused,
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isRinging) {
                        MaterialTheme.colorScheme.onErrorContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                )
            } else {
                Spacer(modifier = Modifier.height(4.dp))
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics(mergeDescendants = true) {
                            progressBarRangeInfo = ProgressBarRangeInfo(progress, 0f..1f)
                        },
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            val primaryInteraction = remember { MutableInteractionSource() }
            val restartInteraction = remember { MutableInteractionSource() }
            val dismissInteraction = remember { MutableInteractionSource() }

            if (isRinging) {
                ButtonGroup(modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = onDismiss,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError,
                        ),
                        modifier = Modifier.weight(1.2f).animateWidth(primaryInteraction),
                        interactionSource = primaryInteraction,
                    ) {
                        Text(
                            text = stringResource(R.string.watch_action_stop),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    FilledTonalIconButton(
                        onClick = onRestart,
                        modifier = Modifier.animateWidth(restartInteraction),
                        interactionSource = restartInteraction,
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_replay),
                            contentDescription = stringResource(R.string.watch_action_restart),
                            modifier = Modifier.size(IconButtonDefaults.SmallIconSize),
                        )
                    }
                }
            } else {
                ButtonGroup(modifier = Modifier.fillMaxWidth()) {
                    FilledIconButton(
                        onClick = if (isPaused) onResume else onPause,
                        modifier = Modifier.animateWidth(primaryInteraction),
                        interactionSource = primaryInteraction,
                    ) {
                        Icon(
                            painter = painterResource(
                                if (isPaused) R.drawable.ic_play_arrow else R.drawable.ic_pause,
                            ),
                            contentDescription = stringResource(
                                if (isPaused) R.string.watch_action_resume else R.string.watch_action_pause,
                            ),
                            modifier = Modifier.size(IconButtonDefaults.SmallIconSize),
                        )
                    }
                    FilledTonalIconButton(
                        onClick = onRestart,
                        modifier = Modifier.animateWidth(restartInteraction),
                        interactionSource = restartInteraction,
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_replay),
                            contentDescription = stringResource(R.string.watch_action_restart),
                            modifier = Modifier.size(IconButtonDefaults.SmallIconSize),
                        )
                    }
                    FilledTonalIconButton(
                        onClick = onDismiss,
                        modifier = Modifier.animateWidth(dismissInteraction),
                        interactionSource = dismissInteraction,
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_close),
                            contentDescription = stringResource(R.string.watch_action_dismiss),
                            modifier = Modifier.size(IconButtonDefaults.SmallIconSize),
                        )
                    }
                }
            }
        }
    }
}
