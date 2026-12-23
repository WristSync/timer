package com.dev.wristsynctimer.presentation.ui

import android.app.Application
import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.dev.wristsynctimer.BuildConfig
import com.dev.wristsynctimer.R
import com.dev.wristsynctimer.presentation.WatchTimerUiState
import com.dev.wristsynctimer.presentation.theme.WristSyncTimerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class WatchVersionFooterTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun buildConfigAndStringResourceMatchCentralizedVersionProperties() {
        assertTrue(BuildConfig.VERSION_CODE > 0)
        assertTrue(BuildConfig.VERSION_NAME.isNotBlank())

        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals(
            "v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
            context.getString(
                R.string.watch_version_footer_format,
                BuildConfig.VERSION_NAME,
                BuildConfig.VERSION_CODE,
            ),
        )
        assertEquals(
            "v2.3.4 (42)",
            context.getString(
                R.string.watch_version_footer_format,
                "2.3.4",
                42,
            ),
        )
    }

    @Test
    fun watchActiveTimersPageDisplaysVersionFooter() {
        composeTestRule.setContent {
            WristSyncTimerTheme(useDynamicColor = false) {
                WatchActiveTimersPage(
                    uiState = WatchTimerUiState(isLoaded = true),
                    onPauseTimer = {},
                    onResumeTimer = {},
                    onRestartTimer = {},
                    onDismissTimer = {},
                    onForegroundTimerExpired = {},
                    onOpenNewTimer = {},
                    onBrowsePresets = {},
                    onRequestNotifications = {},
                    onOpenFullScreenIntentSettings = {},
                )
            }
        }

        composeTestRule.onNodeWithText("v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun watchActiveTimersPageFormatsCustomVersionFooter() {
        composeTestRule.setContent {
            WristSyncTimerTheme(useDynamicColor = false) {
                WatchActiveTimersPage(
                    uiState = WatchTimerUiState(isLoaded = true),
                    onPauseTimer = {},
                    onResumeTimer = {},
                    onRestartTimer = {},
                    onDismissTimer = {},
                    onForegroundTimerExpired = {},
                    onOpenNewTimer = {},
                    onBrowsePresets = {},
                    onRequestNotifications = {},
                    onOpenFullScreenIntentSettings = {},
                    versionName = "2.3.4",
                    versionCode = 42,
                )
            }
        }

        composeTestRule.onNodeWithText("v2.3.4 (42)")
            .performScrollTo()
            .assertIsDisplayed()
    }
}
