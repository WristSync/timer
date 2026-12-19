package com.dev.wristsynctimer.ui.active

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.dev.wristsynctimer.R
import com.dev.wristsynctimer.shared.R as SharedR
import com.dev.wristsynctimer.shared.database.ActiveTimerEntity
import com.dev.wristsynctimer.shared.model.DeviceOrigin
import com.dev.wristsynctimer.shared.model.TimerStatus
import com.dev.wristsynctimer.shared.timer.TimerTimeFormatter
import com.dev.wristsynctimer.ui.theme.RingingTimerTitleStyle
import com.dev.wristsynctimer.ui.theme.WristSyncTimerTheme

@Composable
fun RingingLockScreenOverlay(
    ringingTimers: List<ActiveTimerEntity>,
    focusedTimerId: String?,
    onStopTimer: (ActiveTimerEntity) -> Unit,
    onRestartTimer: (String) -> Unit,
    onStopAll: () -> Unit,
    onOpenApp: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (ringingTimers.isEmpty()) return

    val primaryTimer = focusedTimerId
        ?.let { id -> ringingTimers.firstOrNull { it.timerId == id } }
        ?: ringingTimers.first()
    val secondaryTimers = ringingTimers.filterNot { it.timerId == primaryTimer.timerId }

    val transition = rememberInfiniteTransition(label = "lockscreen_ring_pulse")
    val iconScale by transition.animateFloat(
        initialValue = 0.92f,
        targetValue = 1.12f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 600),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "lockscreen_icon_scale",
    )

    val primaryLabel = primaryTimer.label.ifBlank {
        stringResource(SharedR.string.timer_default_label)
    }

    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        modifier = modifier.fillMaxSize(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(modifier = Modifier.height(24.dp))

            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(96.dp)
                    .scale(iconScale)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.error),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_notifications_active),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onError,
                    modifier = Modifier.size(48.dp),
                )
            }

            Spacer(modifier = Modifier.height(24.dp))

            Text(
                text = primaryLabel,
                style = RingingTimerTitleStyle,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = stringResource(R.string.ringing_overlay_subtitle),
                style = MaterialTheme.typography.headlineSmall,
                textAlign = TextAlign.Center,
            )

            Spacer(modifier = Modifier.height(4.dp))

            Text(
                text = TimerTimeFormatter.formatDuration(primaryTimer.originalDurationMs),
                style = MaterialTheme.typography.titleMedium,
            )

            Spacer(modifier = Modifier.height(32.dp))

            Button(
                onClick = { onStopTimer(primaryTimer) },
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(64.dp),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_stop),
                    contentDescription = null,
                    modifier = Modifier.size(24.dp),
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = stringResource(R.string.action_stop),
                    style = MaterialTheme.typography.titleLarge,
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            FilledTonalButton(
                onClick = { onRestartTimer(primaryTimer.timerId) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_replay),
                    contentDescription = null,
                    modifier = Modifier.size(22.dp),
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = stringResource(SharedR.string.timer_action_restart),
                    style = MaterialTheme.typography.titleMedium,
                )
            }

            if (secondaryTimers.isNotEmpty()) {
                Spacer(modifier = Modifier.height(24.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.25f))
                Spacer(modifier = Modifier.height(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.ringing_overlay_also_ringing),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    TextButton(onClick = onStopAll) {
                        Text(
                            text = stringResource(R.string.action_stop_all),
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(
                        items = secondaryTimers,
                        key = { it.timerId },
                    ) { timer ->
                        SecondaryRingingRow(
                            timer = timer,
                            onStop = { onStopTimer(timer) },
                            onRestart = { onRestartTimer(timer.timerId) },
                        )
                    }
                }
            } else {
                Spacer(modifier = Modifier.weight(1f))
            }

            TextButton(onClick = onOpenApp) {
                Text(
                    text = stringResource(R.string.action_open_app),
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
            }
        }
    }
}

@Composable
private fun SecondaryRingingRow(
    timer: ActiveTimerEntity,
    onStop: () -> Unit,
    onRestart: () -> Unit,
) {
    val label = timer.label.ifBlank { stringResource(SharedR.string.timer_default_label) }
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
        contentColor = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = TimerTimeFormatter.formatDuration(timer.originalDurationMs),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TextButton(onClick = onRestart) {
                Text(text = stringResource(SharedR.string.timer_action_restart))
            }
            Button(
                onClick = onStop,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                ),
            ) {
                Text(text = stringResource(R.string.action_stop))
            }
        }
    }
}

private fun sampleRingingTimers(): List<ActiveTimerEntity> = listOf(
    ActiveTimerEntity(
        timerId = "ring-1",
        label = "Laundry",
        originalDurationMs = 30 * 60_000L,
        remainingMs = 0L,
        status = TimerStatus.RINGING,
        originDevice = DeviceOrigin.PHONE,
        updatedAtEpochMs = 1_000L,
    ),
    ActiveTimerEntity(
        timerId = "ring-2",
        label = "Laundry",
        originalDurationMs = 5 * 60_000L,
        remainingMs = 0L,
        status = TimerStatus.RINGING,
        originDevice = DeviceOrigin.WEAR,
        updatedAtEpochMs = 900L,
    ),
)

@Preview(name = "Ringing Lock Screen (Light)", showBackground = true)
@Composable
private fun RingingLockScreenLightPreview() {
    WristSyncTimerTheme(darkTheme = false, dynamicColor = false) {
        RingingLockScreenOverlay(
            ringingTimers = sampleRingingTimers(),
            focusedTimerId = "ring-1",
            onStopTimer = {},
            onRestartTimer = {},
            onStopAll = {},
            onOpenApp = {},
        )
    }
}

@Preview(name = "Ringing Lock Screen (Dark)", showBackground = true)
@Composable
private fun RingingLockScreenDarkPreview() {
    WristSyncTimerTheme(darkTheme = true, dynamicColor = false) {
        RingingLockScreenOverlay(
            ringingTimers = sampleRingingTimers(),
            focusedTimerId = "ring-1",
            onStopTimer = {},
            onRestartTimer = {},
            onStopAll = {},
            onOpenApp = {},
        )
    }
}
