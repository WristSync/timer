package com.dev.wristsynctimer

import android.app.Application
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import com.dev.wristsynctimer.widget.WidgetUserPresentReceiver
import kotlinx.coroutines.launch

class WristSyncApplication : Application() {
    lateinit var container: AppContainer
        private set

    private val widgetUserPresentReceiver = WidgetUserPresentReceiver()

    override fun onCreate() {
        super.onCreate()
        container = DefaultAppContainer(this)
        container.notificationHelper.ensureNotificationChannels()
        ContextCompat.registerReceiver(
            this,
            widgetUserPresentReceiver,
            IntentFilter(Intent.ACTION_USER_PRESENT),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        container.applicationScope.launch {
            container.timerSyncEngine.reconcileWithPeer()
            container.presetSyncController.syncAllToPeer()
        }
    }
}
