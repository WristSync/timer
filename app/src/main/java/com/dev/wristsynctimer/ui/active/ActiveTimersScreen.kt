package com.dev.wristsynctimer.ui.active

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.dev.wristsynctimer.R
import com.dev.wristsynctimer.permissions.PhonePermissionStatus
import com.dev.wristsynctimer.shared.R as SharedR
import com.dev.wristsynctimer.shared.database.ActiveTimerEntity
import com.dev.wristsynctimer.shared.database.CustomSoundEntity
import com.dev.wristsynctimer.shared.model.DeviceOrigin
import com.dev.wristsynctimer.shared.model.TimerStatus
import com.dev.wristsynctimer.shared.timer.TimerTimeFormatter
import com.dev.wristsynctimer.ui.PhoneTimerUiState
import com.dev.wristsynctimer.ui.TimerDisplayCalculator
import com.dev.wristsynctimer.ui.components.PermissionBanners
import com.dev.wristsynctimer.ui.theme.TimerReadoutTextStyle
import com.dev.wristsynctimer.ui.theme.WristSyncTimerTheme
import kotlinx.coroutines.delay

private const val TICK_INTERVAL_MS = 200L
private const val FOREGROUND_EXPIRY_GRACE_MS = 500L

private class ActiveIdsHolder(var ids: List<String>? = null)

private data class PendingScrollReveal(
    val targetLazyIndex: Int,
    val token: Int,
)

@Composable
fun ActiveTimersScreen(
    uiState: PhoneTimerUiState,
    onPauseTimer: (String) -> Unit,
    onResumeTimer: (String) -> Unit,
    onRestartTimer: (String) -> Unit,
    onRestartRecentTimer: (ActiveTimerEntity) -> Unit,
    onSaveTimerAsPreset: (ActiveTimerEntity) -> Unit,
    onDismissTimer: (ActiveTimerEntity) -> Unit,
    onForegroundTimerExpired: (String) -> Unit,
    onQuickTimerClick: () -> Unit,
    onRequestNotifications: () -> Unit,
    onOpenExactAlarmSettings: () -> Unit,
    onOpenFullScreenIntentSettings: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenPromotedNotificationsSettings: () -> Unit = {},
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
                delay(TICK_INTERVAL_MS)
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
                nowEpochMs >= endTime + FOREGROUND_EXPIRY_GRACE_MS &&
                expiredNotifiedIds.add(timer.timerId)
            ) {
                onForegroundTimerExpired(timer.timerId)
            }
        }
    }

    val soundsById = remember(uiState.customSounds) { uiState.soundsById }
    val listState = rememberLazyListState()
    val activeTimerIds = remember(uiState.activeTimers) { uiState.activeTimers.map { it.timerId } }
    val headerItemCount = if (uiState.permissionStatus.hasMissingPermissions) 1 else 0
    val previousActiveIdsRef = remember { ActiveIdsHolder() }
    var pendingReveal by remember { mutableStateOf<PendingScrollReveal?>(null) }

    SideEffect {
        if (!uiState.isLoaded) return@SideEffect
        val previousIds = previousActiveIdsRef.ids
        if (previousIds == null) {
            previousActiveIdsRef.ids = activeTimerIds
            return@SideEffect
        }
        if (previousIds == activeTimerIds) return@SideEffect

        val decision = ActiveTimerScrollPlanner.plan(
            previousActiveIds = previousIds,
            currentActiveIds = activeTimerIds,
            headerItemCount = headerItemCount,
            firstVisibleItemIndex = listState.firstVisibleItemIndex,
            firstVisibleItemScrollOffset = listState.firstVisibleItemScrollOffset,
        )
        previousActiveIdsRef.ids = activeTimerIds
        when (decision.action) {
            ActiveTimerScrollActionType.NONE -> Unit
            ActiveTimerScrollActionType.SNAP_TO_INDEX -> {
                // Runs before measure/layout and clears lastKnownFirstItemKey so LazyColumn
                // stays at the top instead of anchoring to the shifted previous first item.
                listState.requestScrollToItem(decision.targetLazyIndex)
            }
            ActiveTimerScrollActionType.REVEAL_INDEX -> {
                val nextToken = (pendingReveal?.token ?: 0) + 1
                pendingReveal = PendingScrollReveal(
                    targetLazyIndex = decision.targetLazyIndex,
                    token = nextToken,
                )
            }
        }
    }

    LaunchedEffect(pendingReveal) {
        val request = pendingReveal ?: return@LaunchedEffect
        // Wait for the new active timer list to be laid out before inspecting visibility.
        withFrameNanos { }
        val layoutInfo = listState.layoutInfo
        val visibleBounds = layoutInfo.visibleItemsInfo.map {
            VisibleItemBounds(index = it.index, offset = it.offset, size = it.size)
        }
        val alreadyVisible = ActiveTimerScrollPlanner.isTargetIndexFullyVisible(
            targetIndex = request.targetLazyIndex,
            visibleItems = visibleBounds,
            viewportStartOffset = layoutInfo.viewportStartOffset,
            viewportEndOffset = layoutInfo.viewportEndOffset,
            afterContentPadding = layoutInfo.afterContentPadding,
        )
        if (!alreadyVisible && request.targetLazyIndex < layoutInfo.totalItemsCount) {
            listState.animateScrollToItem(request.targetLazyIndex)
        }
    }

    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = 12.dp,
            bottom = 96.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (uiState.permissionStatus.hasMissingPermissions) {
            item(key = "permission_banners") {
                PermissionBanners(
                    status = uiState.permissionStatus,
                    onRequestNotifications = onRequestNotifications,
                    onOpenExactAlarmSettings = onOpenExactAlarmSettings,
                    onOpenFullScreenIntentSettings = onOpenFullScreenIntentSettings,
                    onOpenPromotedNotificationsSettings = onOpenPromotedNotificationsSettings,
                )
            }
        }

        if (uiState.activeTimers.isEmpty()) {
            item(key = "empty_active_timers") {
                EmptyActiveTimersCard(
                    onQuickTimerClick = onQuickTimerClick,
                    modifier = Modifier.padding(
                        top = if (uiState.recentTimers.isEmpty()) 48.dp else 16.dp,
                    ),
                )
            }
        } else {
            items(
                items = uiState.activeTimers,
                key = { it.timerId },
            ) { timer ->
                val soundName = timer.soundId?.let { soundsById[it]?.displayName }
                val canSaveAsPreset = uiState.canSaveAsPreset(timer)
                if (timer.status == TimerStatus.RINGING) {
                    RingingTimerCard(
                        timer = timer,
                        soundName = soundName,
                        canSaveAsPreset = canSaveAsPreset,
                        onStop = { onDismissTimer(timer) },
                        onRestart = { onRestartTimer(timer.timerId) },
                        onSaveAsPreset = { onSaveTimerAsPreset(timer) },
                    )
                } else {
                    ActiveTimerCard(
                        timer = timer,
                        soundName = soundName,
                        nowEpochMs = nowEpochMs,
                        canSaveAsPreset = canSaveAsPreset,
                        onPause = { onPauseTimer(timer.timerId) },
                        onResume = { onResumeTimer(timer.timerId) },
                        onRestart = { onRestartTimer(timer.timerId) },
                        onDismiss = { onDismissTimer(timer) },
                        onSaveAsPreset = { onSaveTimerAsPreset(timer) },
                    )
                }
            }
        }

        if (uiState.recentTimers.isNotEmpty()) {
            item(key = "recent_divider") {
                HorizontalDivider(modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
            }
            item(key = "recent_header") {
                Text(
                    text = stringResource(R.string.section_recent_timers),
                    style = MaterialTheme.typography.titleLarge,
                )
            }
            items(
                items = uiState.recentTimers,
                key = { "recent_${it.timerId}" },
            ) { timer ->
                val soundName = timer.soundId?.let { soundsById[it]?.displayName }
                RecentTimerCard(
                    timer = timer,
                    soundName = soundName,
                    canSaveAsPreset = uiState.canSaveAsPreset(timer),
                    onRestart = { onRestartRecentTimer(timer) },
                    onSaveAsPreset = { onSaveTimerAsPreset(timer) },
                )
            }
        }
    }
}

@Composable
private fun RingingTimerCard(
    timer: ActiveTimerEntity,
    soundName: String?,
    canSaveAsPreset: Boolean,
    onStop: () -> Unit,
    onRestart: () -> Unit,
    onSaveAsPreset: () -> Unit,
) {
    val transition = rememberInfiniteTransition(label = "ringing_pulse")
    val pulseScale by transition.animateFloat(
        initialValue = 0.94f,
        targetValue = 1.08f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 650),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "ringing_scale",
    )
    val pulseAlpha by transition.animateFloat(
        initialValue = 0.72f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 650),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "ringing_alpha",
    )
    val displayLabel = timer.label.ifBlank { stringResource(SharedR.string.timer_default_label) }

    Card(
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer,
        ),
        border = BorderStroke(2.dp, MaterialTheme.colorScheme.error),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(48.dp)
                        .scale(pulseScale)
                        .alpha(pulseAlpha)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.error),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_notifications_active),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onError,
                        modifier = Modifier.size(26.dp),
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = displayLabel,
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = stringResource(SharedR.string.timer_status_ringing),
                        style = MaterialTheme.typography.labelLarge,
                    )
                    TimerMetadataLine(
                        originalDurationMs = timer.originalDurationMs,
                        soundName = soundName,
                        originDevice = timer.originDevice,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(
                    onClick = onStop,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_stop),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(text = stringResource(R.string.action_stop))
                }
                FilledTonalButton(
                    onClick = onRestart,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_replay),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(text = stringResource(SharedR.string.timer_action_restart))
                }
            }

            if (canSaveAsPreset) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(
                        onClick = onSaveAsPreset,
                        colors = ButtonDefaults.textButtonColors(
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        ),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_bookmark_add),
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(text = stringResource(R.string.action_save_as_preset))
                    }
                }
            }
        }
    }
}

@Composable
private fun ActiveTimerCard(
    timer: ActiveTimerEntity,
    soundName: String?,
    nowEpochMs: Long,
    canSaveAsPreset: Boolean,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onRestart: () -> Unit,
    onDismiss: () -> Unit,
    onSaveAsPreset: () -> Unit,
) {
    val isRunning = timer.status == TimerStatus.RUNNING
    val remainingMs = TimerDisplayCalculator.computeRemainingMs(timer, nowEpochMs)
    val progress = TimerDisplayCalculator.computeProgress(timer, nowEpochMs)
    val displayLabel = timer.label.ifBlank { stringResource(SharedR.string.timer_default_label) }

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isRunning) {
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
            } else {
                MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
            },
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = displayLabel,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    TimerMetadataLine(
                        originalDurationMs = timer.originalDurationMs,
                        soundName = soundName,
                        originDevice = timer.originDevice,
                    )
                }
                if (!isRunning) {
                    Surface(
                        color = MaterialTheme.colorScheme.tertiaryContainer,
                        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                        shape = RoundedCornerShape(999.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.timer_status_paused_label),
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                }
            }

            Text(
                text = TimerTimeFormatter.formatDuration(remainingMs),
                style = TimerReadoutTextStyle,
                color = if (isRunning) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )

            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(999.dp)),
                color = if (isRunning) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.tertiary
                },
                trackColor = MaterialTheme.colorScheme.surfaceVariant,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (isRunning) {
                    Button(
                        onClick = onPause,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_pause),
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(text = stringResource(SharedR.string.timer_action_pause))
                    }
                } else {
                    Button(
                        onClick = onResume,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_play_arrow),
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(text = stringResource(SharedR.string.timer_action_resume))
                    }
                }

                FilledTonalButton(
                    onClick = onRestart,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_replay),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = stringResource(SharedR.string.timer_action_restart),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                OutlinedButton(
                    onClick = onDismiss,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_stop),
                        contentDescription = stringResource(SharedR.string.timer_action_dismiss),
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            if (canSaveAsPreset) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(onClick = onSaveAsPreset) {
                        Icon(
                            painter = painterResource(R.drawable.ic_bookmark_add),
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(text = stringResource(R.string.action_save_as_preset))
                    }
                }
            }
        }
    }
}

@Composable
private fun RecentTimerCard(
    timer: ActiveTimerEntity,
    soundName: String?,
    canSaveAsPreset: Boolean,
    onRestart: () -> Unit,
    onSaveAsPreset: () -> Unit,
) {
    val displayLabel = timer.label.ifBlank { stringResource(SharedR.string.timer_default_label) }
    val metaParts = buildList {
        add(TimerTimeFormatter.formatDuration(timer.originalDurationMs))
        if (!soundName.isNullOrBlank()) {
            add(soundName)
        }
        if (timer.originDevice == DeviceOrigin.WEAR) {
            add(stringResource(R.string.timer_meta_from_watch))
        }
    }

    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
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
                        text = metaParts.joinToString(separator = " • "),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                FilledTonalButton(onClick = onRestart) {
                    Icon(
                        painter = painterResource(R.drawable.ic_replay),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(SharedR.string.timer_action_restart),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (canSaveAsPreset) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(onClick = onSaveAsPreset) {
                        Icon(
                            painter = painterResource(R.drawable.ic_bookmark_add),
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(text = stringResource(R.string.action_save_as_preset))
                    }
                }
            }
        }
    }
}

@Composable
private fun TimerMetadataLine(
    originalDurationMs: Long,
    soundName: String?,
    originDevice: String,
    modifier: Modifier = Modifier,
) {
    val parts = buildList {
        add(
            stringResource(
                R.string.timer_meta_original_format,
                TimerTimeFormatter.formatDuration(originalDurationMs),
            ),
        )
        if (!soundName.isNullOrBlank()) {
            add(soundName)
        }
        if (originDevice == DeviceOrigin.WEAR) {
            add(stringResource(R.string.timer_meta_from_watch))
        }
    }
    Text(
        text = parts.joinToString(separator = " • "),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}

@Composable
private fun EmptyActiveTimersCard(
    onQuickTimerClick: () -> Unit,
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
            modifier = Modifier.size(72.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    painter = painterResource(R.drawable.ic_nav_timers),
                    contentDescription = null,
                    modifier = Modifier.size(36.dp),
                )
            }
        }
        Text(
            text = stringResource(R.string.empty_active_timers_title),
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
        )
        Text(
            text = stringResource(R.string.empty_active_timers_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(4.dp))
        Button(onClick = onQuickTimerClick) {
            Icon(
                painter = painterResource(R.drawable.ic_add),
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(text = stringResource(R.string.action_quick_timer))
        }
    }
}

private fun sampleActiveTimersState(): PhoneTimerUiState {
    val now = System.currentTimeMillis()
    val sound = CustomSoundEntity(
        soundId = "s1",
        displayName = "Soft Chime",
        localFileName = "s1.mp3",
        sha256 = "abc",
        updatedAtEpochMs = now,
    )
    return PhoneTimerUiState(
        isLoaded = true,
        customSounds = listOf(sound),
        permissionStatus = PhonePermissionStatus(needsFullScreenIntentSettings = true),
        activeTimers = listOf(
            ActiveTimerEntity(
                timerId = "t-ring",
                label = "Laundry",
                originalDurationMs = 30 * 60_000L,
                remainingMs = 0L,
                endTimeEpochMs = null,
                status = TimerStatus.RINGING,
                soundId = "s1",
                originDevice = DeviceOrigin.PHONE,
                updatedAtEpochMs = now,
            ),
            ActiveTimerEntity(
                timerId = "t-run",
                label = "Laundry",
                originalDurationMs = 15 * 60_000L,
                remainingMs = 9 * 60_000L,
                endTimeEpochMs = now + 9 * 60_000L,
                status = TimerStatus.RUNNING,
                soundId = null,
                originDevice = DeviceOrigin.WEAR,
                updatedAtEpochMs = now,
            ),
            ActiveTimerEntity(
                timerId = "t-pause",
                label = "Tea",
                originalDurationMs = 5 * 60_000L,
                remainingMs = 2 * 60_000L + 15_000L,
                endTimeEpochMs = null,
                status = TimerStatus.PAUSED,
                soundId = "s1",
                originDevice = DeviceOrigin.PHONE,
                updatedAtEpochMs = now,
            ),
        ),
        recentTimers = listOf(
            ActiveTimerEntity(
                timerId = "r-adhoc",
                presetId = null,
                label = "Stretch",
                originalDurationMs = 3 * 60_000L,
                remainingMs = 0L,
                endTimeEpochMs = null,
                status = TimerStatus.DISMISSED,
                soundId = null,
                originDevice = DeviceOrigin.WEAR,
                updatedAtEpochMs = now - 60_000L,
            ),
            ActiveTimerEntity(
                timerId = "r-preset",
                presetId = "p-pasta",
                label = "Pasta",
                originalDurationMs = 10 * 60_000L,
                remainingMs = 0L,
                endTimeEpochMs = null,
                status = TimerStatus.CANCELLED,
                soundId = "s1",
                originDevice = DeviceOrigin.PHONE,
                updatedAtEpochMs = now - 120_000L,
            ),
        ),
    )
}

@Preview(name = "Active Timers (Light)", showBackground = true)
@Composable
private fun ActiveTimersLightPreview() {
    WristSyncTimerTheme(darkTheme = false, dynamicColor = false) {
        Surface {
            ActiveTimersScreen(
                uiState = sampleActiveTimersState(),
                onPauseTimer = {},
                onResumeTimer = {},
                onRestartTimer = {},
                onRestartRecentTimer = {},
                onSaveTimerAsPreset = {},
                onDismissTimer = {},
                onForegroundTimerExpired = {},
                onQuickTimerClick = {},
                onRequestNotifications = {},
                onOpenExactAlarmSettings = {},
                onOpenFullScreenIntentSettings = {},
            )
        }
    }
}

@Preview(name = "Active Timers (Dark)", showBackground = true)
@Composable
private fun ActiveTimersDarkPreview() {
    WristSyncTimerTheme(darkTheme = true, dynamicColor = false) {
        Surface {
            ActiveTimersScreen(
                uiState = sampleActiveTimersState(),
                onPauseTimer = {},
                onResumeTimer = {},
                onRestartTimer = {},
                onRestartRecentTimer = {},
                onSaveTimerAsPreset = {},
                onDismissTimer = {},
                onForegroundTimerExpired = {},
                onQuickTimerClick = {},
                onRequestNotifications = {},
                onOpenExactAlarmSettings = {},
                onOpenFullScreenIntentSettings = {},
            )
        }
    }
}
