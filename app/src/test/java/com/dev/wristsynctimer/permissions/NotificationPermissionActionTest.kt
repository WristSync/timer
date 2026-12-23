package com.dev.wristsynctimer.permissions

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import com.dev.wristsynctimer.shared.timer.ExactAlarmHelper
import com.dev.wristsynctimer.timer.NotificationHelper
import com.dev.wristsynctimer.timer.TimerExpiredReceiver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class NotificationPermissionActionTest {

    @Test
    fun decideRequestsRuntimePermissionOnFirstApi33PlusAttempt() {
        val action = NotificationPermissionActionPlanner.decide(
            sdkInt = Build.VERSION_CODES.TIRAMISU,
            hasRuntimePermission = false,
            hasRequestedBefore = false,
            shouldShowRationale = false,
        )
        assertEquals(NotificationPermissionAction.REQUEST_RUNTIME_PERMISSION, action)
    }

    @Test
    fun decideRequestsRuntimePermissionWhenRationaleShouldBeShown() {
        val action = NotificationPermissionActionPlanner.decide(
            sdkInt = Build.VERSION_CODES.UPSIDE_DOWN_CAKE,
            hasRuntimePermission = false,
            hasRequestedBefore = true,
            shouldShowRationale = true,
        )
        assertEquals(NotificationPermissionAction.REQUEST_RUNTIME_PERMISSION, action)
    }

    @Test
    fun decideOpensSettingsWhenPermanentlyDeniedOnApi33Plus() {
        val action = NotificationPermissionActionPlanner.decide(
            sdkInt = Build.VERSION_CODES.VANILLA_ICE_CREAM,
            hasRuntimePermission = false,
            hasRequestedBefore = true,
            shouldShowRationale = false,
        )
        assertEquals(NotificationPermissionAction.OPEN_NOTIFICATION_SETTINGS, action)
    }

    @Test
    fun decideOpensSettingsOnApi32WhenDisabled() {
        val action = NotificationPermissionActionPlanner.decide(
            sdkInt = Build.VERSION_CODES.S_V2,
            hasRuntimePermission = true,
            hasRequestedBefore = false,
            shouldShowRationale = false,
        )
        assertEquals(NotificationPermissionAction.OPEN_NOTIFICATION_SETTINGS, action)
    }

    @Test
    fun decideOpensSettingsOnApi35WhenRuntimePermissionGrantedButOsNotificationsDisabled() {
        val action = NotificationPermissionActionPlanner.decide(
            sdkInt = Build.VERSION_CODES.VANILLA_ICE_CREAM,
            hasRuntimePermission = true,
            hasRequestedBefore = false,
            shouldShowRationale = false,
        )
        assertEquals(NotificationPermissionAction.OPEN_NOTIFICATION_SETTINGS, action)
    }

    @Test
    fun launchFirstAvailableIntentReturnsTrueWhenPrimarySucceeds() {
        val primary = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
        val fallback = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
        val attempted = mutableListOf<String?>()

        val launched = NotificationPermissionActionPlanner.launchFirstAvailableIntent(
            intents = listOf(primary, fallback),
        ) { intent ->
            attempted += intent.action
            true
        }

        assertTrue(launched)
        assertEquals(listOf(Settings.ACTION_APP_NOTIFICATION_SETTINGS), attempted)
    }

    @Test
    fun launchFirstAvailableIntentFallsBackToAppDetailsAndSkipsDuplicates() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val primary = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
        val duplicate = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
        val fallback = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", app.packageName, null),
        )
        val attempted = mutableListOf<String?>()

        val launched = NotificationPermissionActionPlanner.launchFirstAvailableIntent(
            intents = listOf(primary, duplicate, fallback),
        ) { intent ->
            attempted += intent.action
            intent.action == Settings.ACTION_APPLICATION_DETAILS_SETTINGS
        }

        assertTrue(launched)
        assertEquals(
            listOf(
                Settings.ACTION_APP_NOTIFICATION_SETTINGS,
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            ),
            attempted,
        )
    }

    @Test
    fun launchFirstAvailableIntentReturnsFalseWhenAllFail() {
        val attempted = mutableListOf<String?>()

        val launched = NotificationPermissionActionPlanner.launchFirstAvailableIntent(
            intents = listOf(
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS),
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS),
            ),
        ) { intent ->
            attempted += intent.action
            false
        }

        assertFalse(launched)
        assertEquals(
            listOf(
                Settings.ACTION_APP_NOTIFICATION_SETTINGS,
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            ),
            attempted,
        )
    }

    @Test
    fun promptStoreDefaultsFalseAndPersistsAcrossInstances() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val prefsName = "test_notification_prompt_prefs"
        val firstStore = SharedPreferencesNotificationPermissionPromptStore(
            app.getSharedPreferences(prefsName, Context.MODE_PRIVATE),
        )
        assertFalse(firstStore.hasRequestedNotificationPermission())

        firstStore.markNotificationPermissionRequested()
        assertTrue(firstStore.hasRequestedNotificationPermission())

        val secondStore = SharedPreferencesNotificationPermissionPromptStore(
            app.getSharedPreferences(prefsName, Context.MODE_PRIVATE),
        )
        assertTrue(secondStore.hasRequestedNotificationPermission())
    }

    @Test
    @Config(sdk = [32], application = Application::class)
    fun defaultPhonePermissionCheckerReflectsOsDisabledNotificationsOnApi32() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val notificationManager = app.getSystemService(NotificationManager::class.java)
        val shadowNotificationManager = Shadows.shadowOf(notificationManager)
        val checker = DefaultPhonePermissionChecker(
            notificationHelper = NotificationHelper(app),
            exactAlarmHelper = ExactAlarmHelper(app, TimerExpiredReceiver::class.java),
        )

        shadowNotificationManager.setNotificationsEnabled(false)
        assertTrue(checker.check().needsPostNotifications)

        shadowNotificationManager.setNotificationsEnabled(true)
        assertFalse(checker.check().needsPostNotifications)
    }

    @Test
    @Config(sdk = [36], application = Application::class)
    fun defaultPhonePermissionCheckerSuppressesPromotedNotificationsWhileNotificationsDisabled() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val notificationManager = app.getSystemService(NotificationManager::class.java)
        Shadows.shadowOf(notificationManager).setNotificationsEnabled(true)
        Shadows.shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)

        val checker = DefaultPhonePermissionChecker(
            notificationHelper = NotificationHelper(app),
            exactAlarmHelper = ExactAlarmHelper(app, TimerExpiredReceiver::class.java),
        )

        val deniedStatus = checker.check()
        assertTrue(deniedStatus.needsPostNotifications)
        assertFalse(deniedStatus.needsPromotedNotificationsSettings)

        Shadows.shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val grantedStatus = checker.check()
        assertFalse(grantedStatus.needsPostNotifications)
    }
}
