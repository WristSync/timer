package com.dev.wristsynctimer.ui.presets

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToKeyAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToKey
import com.dev.wristsynctimer.BuildConfig
import com.dev.wristsynctimer.ui.PhoneTimerUiState
import com.dev.wristsynctimer.ui.theme.WristSyncTimerTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class PresetsScreenVersionFooterTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun buildConfigUsesCentralizedVersionProperties() {
        assertTrue(BuildConfig.VERSION_CODE > 0)
        assertTrue(BuildConfig.VERSION_NAME.isNotBlank())
    }

    @Test
    fun presetsScreenDisplaysFormattedBuildConfigVersionFooter() {
        composeTestRule.setContent {
            WristSyncTimerTheme(darkTheme = false, dynamicColor = false) {
                PresetsScreen(
                    uiState = PhoneTimerUiState(isLoaded = true),
                    onStartPreset = {},
                    onToggleFavorite = {},
                    onEditPreset = {},
                    onDeletePreset = {},
                    onCreatePresetClick = {},
                    onImportSoundClick = {},
                    onDeleteSound = {},
                )
            }
        }

        composeTestRule.onNode(hasScrollToKeyAction())
            .performScrollToKey("app_version_footer")
        composeTestRule.onNodeWithText("WristSync Timer v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
            .assertIsDisplayed()
    }

    @Test
    fun presetsScreenFormatsCustomVersionFooter() {
        composeTestRule.setContent {
            WristSyncTimerTheme(darkTheme = false, dynamicColor = false) {
                PresetsScreen(
                    uiState = PhoneTimerUiState(isLoaded = true),
                    onStartPreset = {},
                    onToggleFavorite = {},
                    onEditPreset = {},
                    onDeletePreset = {},
                    onCreatePresetClick = {},
                    onImportSoundClick = {},
                    onDeleteSound = {},
                    versionName = "2.3.4",
                    versionCode = 42,
                )
            }
        }

        composeTestRule.onNode(hasScrollToKeyAction())
            .performScrollToKey("app_version_footer")
        composeTestRule.onNodeWithText("WristSync Timer v2.3.4 (42)")
            .assertIsDisplayed()
    }
}
