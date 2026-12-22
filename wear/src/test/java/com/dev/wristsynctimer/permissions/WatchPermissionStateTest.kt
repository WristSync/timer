package com.dev.wristsynctimer.permissions

import android.app.Application
import android.net.Uri
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import com.dev.wristsynctimer.timer.NotificationHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
class WatchPermissionStateTest {

    @Test
    fun hasMissingPermissionsReflectsAllCombinations() {
        assertFalse(
            WatchPermissionStatus(
                needsPostNotifications = false,
                needsFullScreenIntentSettings = false,
            ).hasMissingPermissions,
        )
        assertTrue(
            WatchPermissionStatus(
                needsPostNotifications = true,
                needsFullScreenIntentSettings = false,
            ).hasMissingPermissions,
        )
        assertTrue(
            WatchPermissionStatus(
                needsPostNotifications = false,
                needsFullScreenIntentSettings = true,
            ).hasMissingPermissions,
        )
        assertTrue(
            WatchPermissionStatus(
                needsPostNotifications = true,
                needsFullScreenIntentSettings = true,
            ).hasMissingPermissions,
        )
    }

    @Test
    fun defaultWatchPermissionCheckerTogglesFullScreenIntentNeed() {
        var canUseFullScreen = false
        val checker = DefaultWatchPermissionChecker(
            requiresPostNotifications = { false },
            canUseFullScreenIntent = { canUseFullScreen },
        )

        val missing = checker.check()
        assertFalse(missing.needsPostNotifications)
        assertTrue(missing.needsFullScreenIntentSettings)
        assertTrue(missing.hasMissingPermissions)

        canUseFullScreen = true
        val granted = checker.check()
        assertFalse(granted.needsPostNotifications)
        assertFalse(granted.needsFullScreenIntentSettings)
        assertFalse(granted.hasMissingPermissions)
    }

    @Test
    @Config(sdk = [33])
    fun api33AllowsFullScreenIntentAndUsesAppDetailsFallback() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val helper = NotificationHelper(app)

        assertTrue(helper.canUseFullScreenIntent())
        assertNull(helper.createFullScreenIntentSettingsIntent())

        val appDetailsIntent = helper.createAppDetailsSettingsIntent()
        assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, appDetailsIntent.action)
        assertEquals(Uri.fromParts("package", app.packageName, null), appDetailsIntent.data)
    }

    @Test
    @Config(sdk = [35])
    fun api35ProvidesFullScreenIntentSettingsIntentAndChecksHelper() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val helper = NotificationHelper(app)

        val settingsIntent = helper.createFullScreenIntentSettingsIntent()
        assertNotNull(settingsIntent)
        requireNotNull(settingsIntent)
        assertEquals(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, settingsIntent.action)
        assertEquals(Uri.fromParts("package", app.packageName, null), settingsIntent.data)

        val status = DefaultWatchPermissionChecker(helper).check()
        assertEquals(!helper.canUseFullScreenIntent(), status.needsFullScreenIntentSettings)
    }
}
