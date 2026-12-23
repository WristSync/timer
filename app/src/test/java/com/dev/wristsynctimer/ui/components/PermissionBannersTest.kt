package com.dev.wristsynctimer.ui.components

import android.app.Application
import android.content.ActivityNotFoundException
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.dev.wristsynctimer.permissions.PhonePermissionStatus
import com.dev.wristsynctimer.ui.PhoneTimerUiState
import com.dev.wristsynctimer.ui.WristSyncPhoneApp
import com.dev.wristsynctimer.ui.active.ActiveTimersScreen
import com.dev.wristsynctimer.ui.theme.WristSyncTimerTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class PermissionBannersTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun notificationsBannerHandlesAllowButtonAndCardClick() {
        var requestCount = 0

        composeTestRule.setContent {
            WristSyncTimerTheme(darkTheme = false, dynamicColor = false) {
                PermissionBanners(
                    status = PhonePermissionStatus(needsPostNotifications = true),
                    onRequestNotifications = { requestCount++ },
                    onOpenExactAlarmSettings = {},
                    onOpenFullScreenIntentSettings = {},
                )
            }
        }

        composeTestRule.onNodeWithText("Notifications disabled").assertIsDisplayed()
        composeTestRule.onNodeWithText("Allow").assertIsDisplayed()

        composeTestRule.onNodeWithText("Allow").performClick()
        assertEquals(1, requestCount)

        composeTestRule.onNodeWithText("Notifications disabled").performClick()
        assertEquals(2, requestCount)
    }

    @Test
    fun settingsBannersInvokeRespectiveCallbacksWhenTapped() {
        var exactAlarmClicks = 0
        var fullScreenClicks = 0
        var promotedClicks = 0

        composeTestRule.setContent {
            WristSyncTimerTheme(darkTheme = false, dynamicColor = false) {
                PermissionBanners(
                    status = PhonePermissionStatus(
                        needsExactAlarmSettings = true,
                        needsFullScreenIntentSettings = true,
                        needsPromotedNotificationsSettings = true,
                    ),
                    onRequestNotifications = {},
                    onOpenExactAlarmSettings = { exactAlarmClicks++ },
                    onOpenFullScreenIntentSettings = { fullScreenClicks++ },
                    onOpenPromotedNotificationsSettings = { promotedClicks++ },
                )
            }
        }

        composeTestRule.onNodeWithText("Exact alarms unavailable").performClick()
        composeTestRule.onNodeWithText("Full-screen alerts off").performClick()
        composeTestRule.onNodeWithText("Live status bar chip off").performClick()

        assertEquals(1, exactAlarmClicks)
        assertEquals(1, fullScreenClicks)
        assertEquals(1, promotedClicks)
    }

    @Test
    fun activeTimersScreenWiresNotificationActionAndHidesBannerWhenGranted() {
        var requestCount = 0
        var uiState by mutableStateOf(
            PhoneTimerUiState(
                isLoaded = true,
                permissionStatus = PhonePermissionStatus(needsPostNotifications = true),
            ),
        )

        composeTestRule.setContent {
            WristSyncTimerTheme(darkTheme = false, dynamicColor = false) {
                ActiveTimersScreen(
                    uiState = uiState,
                    onPauseTimer = {},
                    onResumeTimer = {},
                    onRestartTimer = {},
                    onRestartRecentTimer = {},
                    onSaveTimerAsPreset = {},
                    onDismissTimer = {},
                    onForegroundTimerExpired = {},
                    onQuickTimerClick = {},
                    onRequestNotifications = {
                        requestCount++
                        uiState = uiState.copy(
                            permissionStatus = PhonePermissionStatus(needsPostNotifications = false),
                        )
                    },
                    onOpenExactAlarmSettings = {},
                    onOpenFullScreenIntentSettings = {},
                )
            }
        }

        composeTestRule.onNodeWithText("Notifications disabled").assertIsDisplayed()
        composeTestRule.onNodeWithText("Allow").performClick()
        composeTestRule.waitForIdle()

        assertEquals(1, requestCount)
        composeTestRule.onNodeWithText("Notifications disabled").assertDoesNotExist()
    }

    @Test
    fun wristSyncPhoneAppRefreshesOnResumeAndFallsBackToAppDetailsSettings() {
        var refreshCount = 0
        val launchedActions = mutableListOf<String?>()
        val lifecycleOwner = TestLifecycleOwner()

        composeTestRule.setContent {
            val baseContext = LocalContext.current
            val interceptingContext = object : ContextWrapper(baseContext) {
                override fun startActivity(intent: Intent) {
                    launchedActions += intent.action
                    if (intent.action == Settings.ACTION_APP_NOTIFICATION_SETTINGS) {
                        throw ActivityNotFoundException("No notification settings handler")
                    }
                }
            }

            WristSyncTimerTheme(darkTheme = false, dynamicColor = false) {
                CompositionLocalProvider(
                    LocalContext provides interceptingContext,
                    LocalLifecycleOwner provides lifecycleOwner,
                ) {
                    WristSyncPhoneApp(
                        uiState = PhoneTimerUiState(
                            isLoaded = true,
                            permissionStatus = PhonePermissionStatus(needsPostNotifications = true),
                        ),
                        showFullScreenRinging = false,
                        focusedRingingTimerId = null,
                        onDismissFullScreenRinging = {},
                        onRefreshPermissions = { refreshCount++ },
                        onSelectThemeMode = {},
                        onStartAdHocTimer = { _, _, _, _ -> },
                        onStartPreset = {},
                        onPauseTimer = {},
                        onResumeTimer = {},
                        onRestartTimer = {},
                        onRestartRecentTimer = {},
                        onSaveTimerAsPreset = {},
                        onDismissTimer = {},
                        onStopAllRinging = {},
                        onForegroundTimerExpired = {},
                        onSavePreset = { _, _, _, _, _ -> },
                        onToggleFavorite = {},
                        onDeletePreset = {},
                        onImportSound = { _, _ -> },
                        onDeleteSound = {},
                        onToggleSoundPreview = {},
                        onStopSoundPreview = {},
                        onConsumeUserMessage = {},
                        createExactAlarmSettingsIntent = { null },
                        createFullScreenIntentSettingsIntent = { null },
                        createAppNotificationSettingsIntent = {
                            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                                putExtra(Settings.EXTRA_APP_PACKAGE, baseContext.packageName)
                            }
                        },
                        createPromotedNotificationsSettingsIntent = {
                            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        },
                        hasPostNotificationsRuntimePermission = { false },
                        hasRequestedNotificationPermission = { true },
                        onMarkNotificationPermissionRequested = {},
                        createAppDetailsSettingsIntent = {
                            Intent(
                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.fromParts("package", baseContext.packageName, null),
                            )
                        },
                    )
                }
            }
        }

        composeTestRule.runOnIdle {
            lifecycleOwner.moveTo(Lifecycle.State.RESUMED)
        }
        composeTestRule.waitForIdle()
        assertEquals(1, refreshCount)

        composeTestRule.onNodeWithText("Allow").performClick()
        composeTestRule.waitForIdle()
        assertEquals(
            listOf(
                Settings.ACTION_APP_NOTIFICATION_SETTINGS,
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            ),
            launchedActions,
        )
    }

    private class TestLifecycleOwner : LifecycleOwner {
        private val registry = LifecycleRegistry.createUnsafe(this).apply {
            currentState = Lifecycle.State.CREATED
        }

        override val lifecycle: Lifecycle
            get() = registry

        fun moveTo(state: Lifecycle.State) {
            registry.currentState = state
        }
    }
}
