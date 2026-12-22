package com.dev.wristsynctimer.ui

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.dev.wristsynctimer.R
import com.dev.wristsynctimer.shared.R as SharedR
import com.dev.wristsynctimer.shared.database.ActiveTimerEntity
import com.dev.wristsynctimer.shared.database.CustomSoundEntity
import com.dev.wristsynctimer.shared.database.TimerPresetEntity
import com.dev.wristsynctimer.ui.active.ActiveTimersScreen
import com.dev.wristsynctimer.ui.active.AdHocTimerSheet
import com.dev.wristsynctimer.ui.active.RingingLockScreenOverlay
import com.dev.wristsynctimer.ui.presets.PresetEditorSheet
import com.dev.wristsynctimer.ui.presets.PresetsScreen
import com.dev.wristsynctimer.ui.theme.ThemeMode

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WristSyncPhoneApp(
    uiState: PhoneTimerUiState,
    showFullScreenRinging: Boolean,
    focusedRingingTimerId: String?,
    onDismissFullScreenRinging: () -> Unit,
    onRefreshPermissions: () -> Unit,
    onSelectThemeMode: (ThemeMode) -> Unit,
    onStartAdHocTimer: (
        label: String,
        durationMs: Long,
        soundId: String?,
        saveAsPreset: Boolean,
    ) -> Unit,
    onStartPreset: (TimerPresetEntity) -> Unit,
    onPauseTimer: (String) -> Unit,
    onResumeTimer: (String) -> Unit,
    onRestartTimer: (String) -> Unit,
    onRestartRecentTimer: (ActiveTimerEntity) -> Unit,
    onSaveTimerAsPreset: (ActiveTimerEntity) -> Unit,
    onDismissTimer: (ActiveTimerEntity) -> Unit,
    onStopAllRinging: () -> Unit,
    onForegroundTimerExpired: (String) -> Unit,
    onSavePreset: (
        existingPresetId: String?,
        label: String,
        durationMs: Long,
        isFavorite: Boolean,
        soundId: String?,
    ) -> Unit,
    onToggleFavorite: (TimerPresetEntity) -> Unit,
    onDeletePreset: (String) -> Unit,
    onImportSound: (android.net.Uri, onImported: ((CustomSoundEntity) -> Unit)?) -> Unit,
    onDeleteSound: (String) -> Unit,
    onToggleSoundPreview: (CustomSoundEntity) -> Unit,
    onStopSoundPreview: () -> Unit,
    onConsumeUserMessage: () -> Unit,
    createExactAlarmSettingsIntent: () -> Intent?,
    createFullScreenIntentSettingsIntent: () -> Intent?,
    createAppNotificationSettingsIntent: () -> Intent,
    createPromotedNotificationsSettingsIntent: () -> Intent,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val snackbarHostState = remember { SnackbarHostState() }

    var destination by rememberSaveable { mutableStateOf(PhoneDestination.ACTIVE_TIMERS) }
    var showAdHocSheet by rememberSaveable { mutableStateOf(false) }
    var adHocSelectedSoundId by rememberSaveable { mutableStateOf<String?>(null) }

    var showPresetSheet by remember { mutableStateOf(false) }
    var editingPreset by remember { mutableStateOf<TimerPresetEntity?>(null) }
    var presetSelectedSoundId by rememberSaveable { mutableStateOf<String?>(null) }

    var hasAttemptedNotificationPrompt by rememberSaveable { mutableStateOf(false) }
    var pendingSoundImportTarget by remember { mutableStateOf(SoundImportTarget.NONE) }

    val openDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        val target = pendingSoundImportTarget
        pendingSoundImportTarget = SoundImportTarget.NONE
        if (uri != null) {
            val callback: ((CustomSoundEntity) -> Unit)? = when (target) {
                SoundImportTarget.AD_HOC_SHEET -> { imported ->
                    adHocSelectedSoundId = imported.soundId
                }
                SoundImportTarget.PRESET_SHEET -> { imported ->
                    presetSelectedSoundId = imported.soundId
                }
                SoundImportTarget.NONE -> null
            }
            onImportSound(uri, callback)
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { _ ->
        hasAttemptedNotificationPrompt = true
        onRefreshPermissions()
    }

    val launchSoundPicker: (SoundImportTarget) -> Unit = { target ->
        pendingSoundImportTarget = target
        openDocumentLauncher.launch(arrayOf("audio/mpeg", "audio/*"))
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

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> onRefreshPermissions()
                Lifecycle.Event.ON_STOP -> onStopSoundPreview()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(destination) {
        onStopSoundPreview()
    }

    val hasRingingTimers = uiState.ringingTimers.isNotEmpty()
    LaunchedEffect(hasRingingTimers) {
        if (hasRingingTimers) {
            onStopSoundPreview()
        }
    }

    LaunchedEffect(uiState.userMessage) {
        val message = uiState.userMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        onConsumeUserMessage()
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            text = stringResource(
                                when (destination) {
                                    PhoneDestination.ACTIVE_TIMERS -> R.string.title_active_timers
                                    PhoneDestination.PRESETS -> R.string.title_presets
                                },
                            ),
                        )
                    },
                    actions = {
                        if (destination == PhoneDestination.PRESETS) {
                            IconButton(
                                onClick = { launchSoundPicker(SoundImportTarget.NONE) },
                                enabled = !uiState.isImportingSound,
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_audio_file),
                                    contentDescription = stringResource(R.string.action_import_mp3),
                                )
                            }
                        }
                        ThemeSwitcherAction(
                            currentMode = uiState.themeMode,
                            onSelectThemeMode = onSelectThemeMode,
                        )
                    },
                )
            },
            bottomBar = {
                NavigationBar {
                    NavigationBarItem(
                        selected = destination == PhoneDestination.ACTIVE_TIMERS,
                        onClick = { destination = PhoneDestination.ACTIVE_TIMERS },
                        icon = {
                            BadgedBox(
                                badge = {
                                    if (uiState.activeTimers.isNotEmpty()) {
                                        Badge {
                                            Text(text = uiState.activeTimers.size.toString())
                                        }
                                    }
                                },
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_nav_timers),
                                    contentDescription = null,
                                )
                            }
                        },
                        label = { Text(text = stringResource(R.string.nav_active_timers)) },
                    )
                    NavigationBarItem(
                        selected = destination == PhoneDestination.PRESETS,
                        onClick = { destination = PhoneDestination.PRESETS },
                        icon = {
                            Icon(
                                painter = painterResource(R.drawable.ic_nav_presets),
                                contentDescription = null,
                            )
                        },
                        label = { Text(text = stringResource(R.string.nav_presets)) },
                    )
                }
            },
            floatingActionButton = {
                when (destination) {
                    PhoneDestination.ACTIVE_TIMERS -> {
                        ExtendedFloatingActionButton(
                            onClick = {
                                adHocSelectedSoundId = null
                                showAdHocSheet = true
                            },
                            icon = {
                                Icon(
                                    painter = painterResource(R.drawable.ic_add),
                                    contentDescription = null,
                                )
                            },
                            text = { Text(text = stringResource(R.string.action_quick_timer)) },
                        )
                    }
                    PhoneDestination.PRESETS -> {
                        ExtendedFloatingActionButton(
                            onClick = {
                                editingPreset = null
                                presetSelectedSoundId = null
                                showPresetSheet = true
                            },
                            icon = {
                                Icon(
                                    painter = painterResource(R.drawable.ic_add),
                                    contentDescription = null,
                                )
                            },
                            text = { Text(text = stringResource(R.string.action_new_preset)) },
                        )
                    }
                }
            },
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                if (destination == PhoneDestination.PRESETS && uiState.ringingTimers.isNotEmpty()) {
                    CompactRingingBanner(
                        ringingTimers = uiState.ringingTimers,
                        onStop = {
                            val first = uiState.ringingTimers.first()
                            onDismissTimer(first)
                        },
                        onRestart = {
                            val first = uiState.ringingTimers.first()
                            onRestartTimer(first.timerId)
                        },
                        onView = { destination = PhoneDestination.ACTIVE_TIMERS },
                    )
                }

                when (destination) {
                    PhoneDestination.ACTIVE_TIMERS -> {
                        ActiveTimersScreen(
                            uiState = uiState,
                            onPauseTimer = onPauseTimer,
                            onResumeTimer = onResumeTimer,
                            onRestartTimer = onRestartTimer,
                            onRestartRecentTimer = onRestartRecentTimer,
                            onSaveTimerAsPreset = onSaveTimerAsPreset,
                            onDismissTimer = onDismissTimer,
                            onForegroundTimerExpired = onForegroundTimerExpired,
                            onQuickTimerClick = {
                                adHocSelectedSoundId = null
                                showAdHocSheet = true
                            },
                            onRequestNotifications = requestNotificationsOrOpenSettings,
                            onOpenExactAlarmSettings = {
                                createExactAlarmSettingsIntent()?.let(context::startActivitySafely)
                            },
                            onOpenFullScreenIntentSettings = {
                                createFullScreenIntentSettingsIntent()
                                    ?.let(context::startActivitySafely)
                            },
                            onOpenPromotedNotificationsSettings = {
                                val promotionIntent = createPromotedNotificationsSettingsIntent()
                                if (!context.startActivitySafely(promotionIntent) &&
                                    promotionIntent.action != Settings.ACTION_APP_NOTIFICATION_SETTINGS
                                ) {
                                    context.startActivitySafely(createAppNotificationSettingsIntent())
                                }
                            },
                        )
                    }
                    PhoneDestination.PRESETS -> {
                        PresetsScreen(
                            uiState = uiState,
                            onStartPreset = { preset ->
                                onStartPreset(preset)
                                destination = PhoneDestination.ACTIVE_TIMERS
                            },
                            onToggleFavorite = onToggleFavorite,
                            onEditPreset = { preset ->
                                editingPreset = preset
                                presetSelectedSoundId = preset.soundId
                                showPresetSheet = true
                            },
                            onDeletePreset = onDeletePreset,
                            onCreatePresetClick = {
                                editingPreset = null
                                presetSelectedSoundId = null
                                showPresetSheet = true
                            },
                            onImportSoundClick = { launchSoundPicker(SoundImportTarget.NONE) },
                            onDeleteSound = onDeleteSound,
                            onToggleSoundPreview = onToggleSoundPreview,
                            onStopSoundPreview = onStopSoundPreview,
                        )
                    }
                }
            }
        }

        if (showAdHocSheet) {
            AdHocTimerSheet(
                customSounds = uiState.customSounds,
                isImportingSound = uiState.isImportingSound,
                selectedSoundId = adHocSelectedSoundId,
                onSelectedSoundChange = { adHocSelectedSoundId = it },
                onImportSoundClick = { launchSoundPicker(SoundImportTarget.AD_HOC_SHEET) },
                onStartTimer = { label, durationMs, soundId, saveAsPreset ->
                    onStartAdHocTimer(label, durationMs, soundId, saveAsPreset)
                    showAdHocSheet = false
                    destination = PhoneDestination.ACTIVE_TIMERS
                },
                onDismiss = { showAdHocSheet = false },
                previewingSoundId = uiState.previewingSoundId,
                onToggleSoundPreview = onToggleSoundPreview,
                onStopSoundPreview = onStopSoundPreview,
            )
        }

        if (showPresetSheet) {
            PresetEditorSheet(
                editingPreset = editingPreset,
                customSounds = uiState.customSounds,
                isImportingSound = uiState.isImportingSound,
                selectedSoundId = presetSelectedSoundId,
                onSelectedSoundChange = { presetSelectedSoundId = it },
                onImportSoundClick = { launchSoundPicker(SoundImportTarget.PRESET_SHEET) },
                onSave = { existingId, label, durationMs, isFavorite, soundId ->
                    onSavePreset(existingId, label, durationMs, isFavorite, soundId)
                    showPresetSheet = false
                    editingPreset = null
                },
                onDismiss = {
                    showPresetSheet = false
                    editingPreset = null
                },
                previewingSoundId = uiState.previewingSoundId,
                onToggleSoundPreview = onToggleSoundPreview,
                onStopSoundPreview = onStopSoundPreview,
            )
        }

        if (showFullScreenRinging && uiState.ringingTimers.isNotEmpty()) {
            RingingLockScreenOverlay(
                ringingTimers = uiState.ringingTimers,
                focusedTimerId = focusedRingingTimerId,
                onStopTimer = onDismissTimer,
                onRestartTimer = onRestartTimer,
                onStopAll = onStopAllRinging,
                onOpenApp = onDismissFullScreenRinging,
            )
        }
    }
}

@Composable
private fun CompactRingingBanner(
    ringingTimers: List<ActiveTimerEntity>,
    onStop: () -> Unit,
    onRestart: () -> Unit,
    onView: () -> Unit,
) {
    val bannerText = if (ringingTimers.size == 1) {
        val label = ringingTimers.first().label.ifBlank {
            stringResource(SharedR.string.timer_default_label)
        }
        stringResource(R.string.ringing_banner_single, label)
    } else {
        pluralStringResource(
            R.plurals.ringing_banner_multiple,
            ringingTimers.size,
            ringingTimers.size,
        )
    }

    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, top = 8.dp, end = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_notifications_active),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(20.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = bannerText,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (ringingTimers.size == 1) {
                TextButton(onClick = onRestart) {
                    Text(text = stringResource(SharedR.string.timer_action_restart))
                }
                TextButton(onClick = onStop) {
                    Text(
                        text = stringResource(R.string.action_stop),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            } else {
                TextButton(onClick = onView) {
                    Text(text = stringResource(R.string.action_view_timers))
                }
            }
        }
    }
}

@Composable
private fun ThemeSwitcherAction(
    currentMode: ThemeMode,
    onSelectThemeMode: (ThemeMode) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val currentModeLabel = stringResource(themeModeLabelRes(currentMode))

    Box {
        IconButton(onClick = { expanded = true }) {
            Icon(
                painter = painterResource(themeModeIconRes(currentMode)),
                contentDescription = stringResource(R.string.cd_theme_switcher, currentModeLabel),
            )
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
        ) {
            ThemeMode.entries.forEach { mode ->
                val isSelected = mode == currentMode
                DropdownMenuItem(
                    text = { Text(text = stringResource(themeModeLabelRes(mode))) },
                    leadingIcon = {
                        Icon(
                            painter = painterResource(themeModeIconRes(mode)),
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                        )
                    },
                    trailingIcon = if (isSelected) {
                        {
                            Icon(
                                painter = painterResource(R.drawable.ic_check),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    } else {
                        null
                    },
                    onClick = {
                        expanded = false
                        onSelectThemeMode(mode)
                    },
                    modifier = Modifier.semantics {
                        selected = isSelected
                        role = Role.RadioButton
                    },
                )
            }
        }
    }
}

private fun themeModeIconRes(mode: ThemeMode): Int = when (mode) {
    ThemeMode.SYSTEM -> R.drawable.ic_theme_system
    ThemeMode.LIGHT -> R.drawable.ic_theme_light
    ThemeMode.DARK -> R.drawable.ic_theme_dark
}

private fun themeModeLabelRes(mode: ThemeMode): Int = when (mode) {
    ThemeMode.SYSTEM -> R.string.theme_mode_system
    ThemeMode.LIGHT -> R.string.theme_mode_light
    ThemeMode.DARK -> R.string.theme_mode_dark
}

private enum class SoundImportTarget {
    NONE,
    AD_HOC_SHEET,
    PRESET_SHEET,
}

private fun Context.startActivitySafely(intent: Intent): Boolean = try {
    startActivity(intent)
    true
} catch (_: ActivityNotFoundException) {
    // Device lacks a Settings handler for this intent.
    false
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
