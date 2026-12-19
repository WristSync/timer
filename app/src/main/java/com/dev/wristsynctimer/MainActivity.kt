package com.dev.wristsynctimer

import android.app.KeyguardManager
import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dev.wristsynctimer.shared.timer.TimerIntentContracts
import com.dev.wristsynctimer.ui.PhoneTimerViewModel
import com.dev.wristsynctimer.ui.PhoneTimerViewModelFactory
import com.dev.wristsynctimer.ui.WristSyncPhoneApp
import com.dev.wristsynctimer.ui.theme.WristSyncTimerTheme
import kotlinx.coroutines.flow.MutableStateFlow

private data class RingingLaunchState(
    val showFullScreenOverlay: Boolean = false,
    val focusedTimerId: String? = null,
    val launchedOverLockScreen: Boolean = false,
)

class MainActivity : ComponentActivity() {
    private val container: AppContainer
        get() = (application as WristSyncApplication).container

    private val keyguardManager: KeyguardManager
        get() = getSystemService(KeyguardManager::class.java)

    private val viewModel: PhoneTimerViewModel by viewModels {
        PhoneTimerViewModelFactory(container)
    }

    private val ringingLaunchState = MutableStateFlow(RingingLaunchState())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState != null) {
            val restored = RingingLaunchState(
                showFullScreenOverlay = savedInstanceState.getBoolean(STATE_SHOW_RINGING, false),
                focusedTimerId = savedInstanceState.getString(STATE_FOCUSED_TIMER_ID),
                launchedOverLockScreen = savedInstanceState.getBoolean(STATE_LAUNCHED_LOCKED, false),
            )
            ringingLaunchState.value = restored
            if (restored.showFullScreenOverlay || restored.launchedOverLockScreen) {
                applyLockScreenFlags(enabled = true)
            }
        } else {
            handleRingingIntent(intent)
        }

        setContent {
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()
            val launchState by ringingLaunchState.collectAsStateWithLifecycle()

            LaunchedEffect(uiState.isLoaded, uiState.ringingTimers.isEmpty(), launchState.showFullScreenOverlay) {
                if (!uiState.isLoaded) return@LaunchedEffect

                val hasRinging = uiState.ringingTimers.isNotEmpty()
                if (hasRinging && (launchState.showFullScreenOverlay || launchState.launchedOverLockScreen)) {
                    applyLockScreenFlags(enabled = true)
                } else if (!hasRinging) {
                    applyLockScreenFlags(enabled = false)
                    val shouldFinish = launchState.launchedOverLockScreen && keyguardManager.isKeyguardLocked
                    if (launchState.showFullScreenOverlay || launchState.launchedOverLockScreen) {
                        ringingLaunchState.value = RingingLaunchState()
                    }
                    if (shouldFinish) {
                        finish()
                    }
                }
            }

            WristSyncTimerTheme {
                WristSyncPhoneApp(
                    uiState = uiState,
                    showFullScreenRinging = launchState.showFullScreenOverlay,
                    focusedRingingTimerId = launchState.focusedTimerId,
                    onDismissFullScreenRinging = ::dismissRingingOverlayAndUnlock,
                    onRefreshPermissions = viewModel::refreshPermissions,
                    onStartAdHocTimer = viewModel::startAdHocTimer,
                    onStartPreset = viewModel::startPreset,
                    onPauseTimer = viewModel::pauseTimer,
                    onResumeTimer = viewModel::resumeTimer,
                    onRestartTimer = viewModel::restartTimer,
                    onDismissTimer = viewModel::dismissTimer,
                    onStopAllRinging = viewModel::stopAllRingingTimers,
                    onForegroundTimerExpired = viewModel::onForegroundTimerExpired,
                    onSavePreset = viewModel::savePreset,
                    onToggleFavorite = viewModel::togglePresetFavorite,
                    onDeletePreset = viewModel::deletePreset,
                    onImportSound = viewModel::importCustomSound,
                    onDeleteSound = viewModel::deleteCustomSound,
                    onConsumeUserMessage = viewModel::consumeUserMessage,
                    createExactAlarmSettingsIntent = container.exactAlarmHelper::createRequestExactAlarmPermissionIntent,
                    createFullScreenIntentSettingsIntent = container.notificationHelper::createFullScreenIntentSettingsIntent,
                    createAppNotificationSettingsIntent = container.notificationHelper::createAppNotificationSettingsIntent,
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
        handleRingingIntent(intent)
    }

    private fun handleRingingIntent(intent: Intent?) {
        val openRinging = intent?.getBooleanExtra(TimerIntentContracts.EXTRA_OPEN_RINGING, false) == true
        if (!openRinging) return

        val timerId = intent.getStringExtra(TimerIntentContracts.EXTRA_TIMER_ID)
        val isLocked = keyguardManager.isKeyguardLocked
        applyLockScreenFlags(enabled = true)
        ringingLaunchState.value = RingingLaunchState(
            showFullScreenOverlay = true,
            focusedTimerId = timerId,
            launchedOverLockScreen = isLocked,
        )
    }

    private fun dismissRingingOverlayAndUnlock() {
        val clearOverlay = {
            applyLockScreenFlags(enabled = false)
            ringingLaunchState.value = RingingLaunchState()
        }
        if (keyguardManager.isKeyguardLocked) {
            keyguardManager.requestDismissKeyguard(
                this,
                object : KeyguardManager.KeyguardDismissCallback() {
                    override fun onDismissSucceeded() {
                        clearOverlay()
                    }
                },
            )
        } else {
            clearOverlay()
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
