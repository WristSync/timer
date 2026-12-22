package com.dev.wristsynctimer.presentation

import android.app.KeyguardManager
import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dev.wristsynctimer.AppContainer
import com.dev.wristsynctimer.WristSyncWearApplication
import com.dev.wristsynctimer.presentation.theme.WristSyncTimerTheme
import com.dev.wristsynctimer.presentation.ui.WristSyncWearApp
import com.dev.wristsynctimer.shared.timer.TimerIntentContracts
import com.dev.wristsynctimer.shared.timer.TimerRecoveryPlanner
import com.dev.wristsynctimer.timer.RingingService
import kotlinx.coroutines.flow.MutableStateFlow

private data class WearRingingLaunchState(
    val showFullScreenOverlay: Boolean = false,
    val focusedTimerId: String? = null,
    val launchedOverLockScreen: Boolean = false,
)

class MainActivity : ComponentActivity() {
    private val container: AppContainer
        get() = (application as WristSyncWearApplication).container

    private val keyguardManager: KeyguardManager
        get() = getSystemService(KeyguardManager::class.java)

    private val viewModel: WatchTimerViewModel by viewModels {
        WatchTimerViewModelFactory(container)
    }

    private val ringingLaunchState = MutableStateFlow(WearRingingLaunchState())
    private val openAdHocToken = MutableStateFlow(0)
    private val navigateHomeToken = MutableStateFlow(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)

        if (savedInstanceState != null) {
            val restored = WearRingingLaunchState(
                showFullScreenOverlay = savedInstanceState.getBoolean(STATE_SHOW_RINGING, false),
                focusedTimerId = savedInstanceState.getString(STATE_FOCUSED_TIMER_ID),
                launchedOverLockScreen = savedInstanceState.getBoolean(STATE_LAUNCHED_LOCKED, false),
            )
            ringingLaunchState.value = restored
        } else {
            handleLaunchIntent(intent)
        }
        applyLockScreenFlags(
            enabled = ringingLaunchState.value.showFullScreenOverlay ||
                ringingLaunchState.value.launchedOverLockScreen,
        )

        setContent {
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()
            val launchState by ringingLaunchState.collectAsStateWithLifecycle()
            val adHocToken by openAdHocToken.collectAsStateWithLifecycle()
            val homeToken by navigateHomeToken.collectAsStateWithLifecycle()

            LaunchedEffect(uiState.isLoaded, uiState.ringingTimers) {
                if (uiState.isLoaded &&
                    uiState.ringingTimers.isNotEmpty() &&
                    !RingingService.isRingingActive
                ) {
                    val primary = TimerRecoveryPlanner.selectPrimaryRingingTimer(uiState.ringingTimers)
                        ?: uiState.ringingTimers.first()
                    container.ringingController.startRinging(primary, uiState.ringingTimers.size)
                }
            }

            LaunchedEffect(
                uiState.isLoaded,
                uiState.ringingTimers.isEmpty(),
                launchState.showFullScreenOverlay,
                launchState.launchedOverLockScreen,
            ) {
                if (!uiState.isLoaded) return@LaunchedEffect

                val hasRinging = uiState.ringingTimers.isNotEmpty()
                if (hasRinging) {
                    applyLockScreenFlags(enabled = true)
                    container.notificationHelper.cancelRingingAlertNotification()
                } else {
                    applyLockScreenFlags(enabled = false)
                    val shouldFinish = launchState.launchedOverLockScreen && keyguardManager.isKeyguardLocked
                    if (launchState.showFullScreenOverlay || launchState.launchedOverLockScreen) {
                        ringingLaunchState.value = WearRingingLaunchState()
                    }
                    if (shouldFinish) {
                        finish()
                    }
                }
            }

            WristSyncTimerTheme {
                WristSyncWearApp(
                    uiState = uiState,
                    showFullScreenRinging = launchState.showFullScreenOverlay,
                    focusedRingingTimerId = launchState.focusedTimerId,
                    launchedOverLockScreen = launchState.launchedOverLockScreen,
                    openAdHocToken = adHocToken,
                    navigateHomeToken = homeToken,
                    onRefreshPermissions = viewModel::refreshPermissions,
                    onStartPreset = viewModel::startPreset,
                    onStartAdHocTimer = { durationMs -> viewModel.startAdHocTimer(durationMs) },
                    onPauseTimer = viewModel::pauseTimer,
                    onResumeTimer = viewModel::resumeTimer,
                    onRestartTimer = viewModel::restartTimer,
                    onDismissTimer = viewModel::dismissTimer,
                    onStopAllRinging = viewModel::stopAllRingingTimers,
                    onForegroundTimerExpired = viewModel::onForegroundTimerExpired,
                    createAppNotificationSettingsIntent = container.notificationHelper::createAppNotificationSettingsIntent,
                    createFullScreenIntentSettingsIntent = container.notificationHelper::createFullScreenIntentSettingsIntent,
                    createAppDetailsSettingsIntent = container.notificationHelper::createAppDetailsSettingsIntent,
                )
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        val current = ringingLaunchState.value
        outState.putBoolean(STATE_SHOW_RINGING, current.showFullScreenOverlay)
        outState.putString(STATE_FOCUSED_TIMER_ID, current.focusedTimerId)
        outState.putBoolean(STATE_LAUNCHED_LOCKED, current.launchedOverLockScreen)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleLaunchIntent(intent)
    }

    private fun handleLaunchIntent(intent: Intent?) {
        if (intent == null) return

        val startPresetId = intent.getStringExtra(WearIntentContracts.EXTRA_START_PRESET_ID)
        if (!startPresetId.isNullOrBlank()) {
            intent.removeExtra(WearIntentContracts.EXTRA_START_PRESET_ID)
            viewModel.startPresetById(startPresetId)
            navigateHomeToken.value += 1
        }

        if (intent.getBooleanExtra(WearIntentContracts.EXTRA_OPEN_AD_HOC, false)) {
            intent.removeExtra(WearIntentContracts.EXTRA_OPEN_AD_HOC)
            openAdHocToken.value += 1
        }

        if (intent.getBooleanExtra(TimerIntentContracts.EXTRA_OPEN_RINGING, false)) {
            val timerId = intent.getStringExtra(TimerIntentContracts.EXTRA_TIMER_ID)
            val isLocked = keyguardManager.isKeyguardLocked
            applyLockScreenFlags(enabled = true)
            ringingLaunchState.value = WearRingingLaunchState(
                showFullScreenOverlay = true,
                focusedTimerId = timerId,
                launchedOverLockScreen = isLocked,
            )
        }
    }

    private fun applyLockScreenFlags(enabled: Boolean) {
        setShowWhenLocked(enabled)
        setTurnScreenOn(enabled)
        if (enabled) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    private companion object {
        const val STATE_SHOW_RINGING = "state_show_ringing"
        const val STATE_FOCUSED_TIMER_ID = "state_focused_timer_id"
        const val STATE_LAUNCHED_LOCKED = "state_launched_locked"
    }
}
