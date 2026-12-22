package com.dev.wristsynctimer.presentation.ui

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.ActivityCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.wear.compose.foundation.pager.HorizontalPager
import androidx.wear.compose.foundation.pager.PagerDefaults
import androidx.wear.compose.foundation.pager.rememberPagerState
import androidx.wear.compose.material3.AnimatedPage
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.HorizontalPagerScaffold
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.PagerScaffoldDefaults
import androidx.wear.compose.ui.tooling.preview.WearPreviewDevices
import androidx.wear.compose.ui.tooling.preview.WearPreviewFontScales
import com.dev.wristsynctimer.presentation.WatchTimerUiState
import com.dev.wristsynctimer.presentation.theme.WristSyncTimerTheme
import com.dev.wristsynctimer.shared.database.ActiveTimerEntity
import com.dev.wristsynctimer.shared.database.TimerPresetEntity
import com.dev.wristsynctimer.shared.model.DeviceOrigin
import com.dev.wristsynctimer.shared.model.TimerStatus
import kotlinx.coroutines.launch

private enum class WearOverlayMode {
    NONE,
    AD_HOC_QUICK,
    AD_HOC_CUSTOM,
}

private const val PAGE_ACTIVE_TIMERS = 0
private const val PAGE_PRESETS = 1
private const val HOME_PAGE_COUNT = 2

@Composable
fun WristSyncWearApp(
    uiState: WatchTimerUiState,
    showFullScreenRinging: Boolean,
    focusedRingingTimerId: String?,
    launchedOverLockScreen: Boolean,
    openAdHocToken: Int,
    navigateHomeToken: Int,
    onRefreshPermissions: () -> Unit,
    onStartPreset: (TimerPresetEntity) -> Unit,
    onStartAdHocTimer: (Long) -> Unit,
    onPauseTimer: (String) -> Unit,
    onResumeTimer: (String) -> Unit,
    onRestartTimer: (String) -> Unit,
    onDismissTimer: (ActiveTimerEntity) -> Unit,
    onStopAllRinging: () -> Unit,
    onForegroundTimerExpired: (String) -> Unit,
    createAppNotificationSettingsIntent: () -> Intent,
    createFullScreenIntentSettingsIntent: () -> Intent?,
    createAppDetailsSettingsIntent: () -> Intent,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val coroutineScope = rememberCoroutineScope()

    var overlayMode by rememberSaveable { mutableStateOf(WearOverlayMode.NONE) }
    var ringingBypassed by rememberSaveable { mutableStateOf(false) }
    var hasAttemptedNotificationPrompt by rememberSaveable { mutableStateOf(false) }
    val pagerState = rememberPagerState(initialPage = PAGE_ACTIVE_TIMERS) { HOME_PAGE_COUNT }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { _ ->
        hasAttemptedNotificationPrompt = true
        onRefreshPermissions()
    }

    val requestNotificationsOrOpenSettings: () -> Unit = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val activity = context.findActivity()
            val canShowRationale = activity != null &&
                ActivityCompat.shouldShowRequestPermissionRationale(
                    activity,
                    Manifest.permission.POST_NOTIFICATIONS,
                )
            if (hasAttemptedNotificationPrompt && !canShowRationale) {
                context.startActivitySafely(createAppNotificationSettingsIntent())
            } else {
                hasAttemptedNotificationPrompt = true
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        } else {
            context.startActivitySafely(createAppNotificationSettingsIntent())
        }
    }

    val openFullScreenIntentSettings: () -> Unit = {
        val fullScreenIntent = createFullScreenIntentSettingsIntent()
        val opened = fullScreenIntent != null && context.startActivitySafely(fullScreenIntent)
        if (!opened) {
            context.startActivitySafely(createAppDetailsSettingsIntent())
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                onRefreshPermissions()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(uiState.ringingTimers.isEmpty(), showFullScreenRinging) {
        if (uiState.ringingTimers.isEmpty() || showFullScreenRinging) {
            ringingBypassed = false
        }
    }

    LaunchedEffect(openAdHocToken) {
        if (openAdHocToken > 0) {
            overlayMode = WearOverlayMode.AD_HOC_QUICK
        }
    }

    LaunchedEffect(navigateHomeToken) {
        if (navigateHomeToken > 0) {
            overlayMode = WearOverlayMode.NONE
            pagerState.scrollToPage(PAGE_ACTIVE_TIMERS)
        }
    }

    val shouldShowRingingScreen = uiState.ringingTimers.isNotEmpty() &&
        (showFullScreenRinging || launchedOverLockScreen || !ringingBypassed)

    AppScaffold {
        when {
            shouldShowRingingScreen -> {
                WatchRingingScreen(
                    ringingTimers = uiState.ringingTimers,
                    focusedTimerId = focusedRingingTimerId,
                    showAllTimersButton = !launchedOverLockScreen && uiState.nonRingingTimers.isNotEmpty(),
                    onStopTimer = onDismissTimer,
                    onRestartTimer = onRestartTimer,
                    onStopAll = onStopAllRinging,
                    onShowAllTimers = { ringingBypassed = true },
                )
            }

            overlayMode == WearOverlayMode.AD_HOC_QUICK -> {
                WatchAdHocLauncherScreen(
                    onStartQuickDuration = { durationMs ->
                        onStartAdHocTimer(durationMs)
                        overlayMode = WearOverlayMode.NONE
                        coroutineScope.launch { pagerState.animateScrollToPage(PAGE_ACTIVE_TIMERS) }
                    },
                    onOpenCustomPicker = { overlayMode = WearOverlayMode.AD_HOC_CUSTOM },
                    onDismiss = { overlayMode = WearOverlayMode.NONE },
                )
            }

            overlayMode == WearOverlayMode.AD_HOC_CUSTOM -> {
                WatchCustomDurationPickerScreen(
                    onStartDuration = { durationMs ->
                        onStartAdHocTimer(durationMs)
                        overlayMode = WearOverlayMode.NONE
                        coroutineScope.launch { pagerState.animateScrollToPage(PAGE_ACTIVE_TIMERS) }
                    },
                    onDismiss = { overlayMode = WearOverlayMode.AD_HOC_QUICK },
                )
            }

            else -> {
                HorizontalPagerScaffold(pagerState = pagerState) {
                    HorizontalPager(
                        state = pagerState,
                        flingBehavior = PagerDefaults.snapFlingBehavior(
                            state = pagerState,
                            maxFlingPages = 1,
                            snapPositionalThreshold = PagerScaffoldDefaults.HighSnapPositionalThreshold,
                            snapAnimationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
                        ),
                        rotaryScrollableBehavior = null,
                    ) { page ->
                        AnimatedPage(pageIndex = page, pagerState = pagerState) {
                            when (page) {
                                PAGE_ACTIVE_TIMERS -> WatchActiveTimersPage(
                                    uiState = uiState,
                                    onPauseTimer = onPauseTimer,
                                    onResumeTimer = onResumeTimer,
                                    onRestartTimer = onRestartTimer,
                                    onDismissTimer = onDismissTimer,
                                    onForegroundTimerExpired = onForegroundTimerExpired,
                                    onOpenNewTimer = { overlayMode = WearOverlayMode.AD_HOC_QUICK },
                                    onBrowsePresets = {
                                        coroutineScope.launch {
                                            pagerState.animateScrollToPage(PAGE_PRESETS)
                                        }
                                    },
                                    onRequestNotifications = requestNotificationsOrOpenSettings,
                                    onOpenFullScreenIntentSettings = openFullScreenIntentSettings,
                                )
                                PAGE_PRESETS -> WatchPresetsPage(
                                    presets = uiState.presets,
                                    onStartPreset = { preset ->
                                        onStartPreset(preset)
                                        coroutineScope.launch {
                                            pagerState.animateScrollToPage(PAGE_ACTIVE_TIMERS)
                                        }
                                    },
                                    onOpenNewTimer = { overlayMode = WearOverlayMode.AD_HOC_QUICK },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private fun Context.startActivitySafely(intent: Intent): Boolean = try {
    startActivity(intent)
    true
} catch (_: ActivityNotFoundException) {
    false
} catch (_: SecurityException) {
    false
}

@WearPreviewDevices
@WearPreviewFontScales
@Composable
private fun WristSyncWearActivePreview() {
    val now = remember { System.currentTimeMillis() }
    val previewState = WatchTimerUiState(
        isLoaded = true,
        activeTimers = listOf(
            ActiveTimerEntity(
                timerId = "t1",
                label = "Laundry",
                originalDurationMs = 1_800_000L,
                remainingMs = 740_000L,
                endTimeEpochMs = now + 740_000L,
                status = TimerStatus.RUNNING,
                originDevice = DeviceOrigin.WEAR,
                updatedAtEpochMs = now,
            ),
        ),
        presets = listOf(
            TimerPresetEntity("p1", "Tea", 180_000L, isFavorite = true, updatedAtEpochMs = now),
            TimerPresetEntity("p2", "Eggs", 420_000L, isFavorite = false, updatedAtEpochMs = now),
        ),
    )
    WristSyncTimerTheme {
        WristSyncWearApp(
            uiState = previewState,
            showFullScreenRinging = false,
            focusedRingingTimerId = null,
            launchedOverLockScreen = false,
            openAdHocToken = 0,
            navigateHomeToken = 0,
            onRefreshPermissions = {},
            onStartPreset = {},
            onStartAdHocTimer = {},
            onPauseTimer = {},
            onResumeTimer = {},
            onRestartTimer = {},
            onDismissTimer = {},
            onStopAllRinging = {},
            onForegroundTimerExpired = {},
            createAppNotificationSettingsIntent = { Intent() },
            createFullScreenIntentSettingsIntent = { null },
            createAppDetailsSettingsIntent = { Intent() },
        )
    }
}
