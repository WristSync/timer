package com.dev.wristsynctimer.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dev.wristsynctimer.R
import com.dev.wristsynctimer.permissions.PhonePermissionStatus

@Composable
fun PermissionBanners(
    status: PhonePermissionStatus,
    onRequestNotifications: () -> Unit,
    onOpenExactAlarmSettings: () -> Unit,
    onOpenFullScreenIntentSettings: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenPromotedNotificationsSettings: () -> Unit = {},
) {
    if (!status.hasMissingPermissions) return

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (status.needsPostNotifications) {
            PermissionBannerCard(
                title = stringResource(R.string.permission_notifications_title),
                body = stringResource(R.string.permission_notifications_body),
                actionLabel = stringResource(R.string.permission_action_allow),
                onActionClick = onRequestNotifications,
            )
        }
        if (status.needsExactAlarmSettings) {
            PermissionBannerCard(
                title = stringResource(R.string.permission_exact_alarm_title),
                body = stringResource(R.string.permission_exact_alarm_body),
                actionLabel = stringResource(R.string.permission_action_open_settings),
                onActionClick = onOpenExactAlarmSettings,
            )
        }
        if (status.needsFullScreenIntentSettings) {
            PermissionBannerCard(
                title = stringResource(R.string.permission_full_screen_title),
                body = stringResource(R.string.permission_full_screen_body),
                actionLabel = stringResource(R.string.permission_action_open_settings),
                onActionClick = onOpenFullScreenIntentSettings,
            )
        }
        if (status.needsPromotedNotificationsSettings) {
            PermissionBannerCard(
                title = stringResource(R.string.permission_promoted_notifications_title),
                body = stringResource(R.string.permission_promoted_notifications_body),
                actionLabel = stringResource(R.string.permission_action_open_settings),
                onActionClick = onOpenPromotedNotificationsSettings,
                iconRes = R.drawable.ic_nav_timers,
                isSubtle = true,
            )
        }
    }
}

@Composable
private fun PermissionBannerCard(
    title: String,
    body: String,
    actionLabel: String,
    onActionClick: () -> Unit,
    iconRes: Int = R.drawable.ic_warning,
    isSubtle: Boolean = false,
) {
    Card(
        onClick = onActionClick,
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isSubtle) {
                MaterialTheme.colorScheme.surfaceVariant
            } else {
                MaterialTheme.colorScheme.tertiaryContainer
            },
            contentColor = if (isSubtle) {
                MaterialTheme.colorScheme.onSurfaceVariant
            } else {
                MaterialTheme.colorScheme.onTertiaryContainer
            },
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, top = 12.dp, end = 8.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = null,
                modifier = Modifier.size(22.dp),
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    text = body,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            TextButton(onClick = onActionClick) {
                Text(text = actionLabel)
            }
        }
    }
}
