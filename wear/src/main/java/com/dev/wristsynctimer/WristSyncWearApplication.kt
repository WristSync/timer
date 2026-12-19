package com.dev.wristsynctimer

import android.app.Application
import kotlinx.coroutines.launch

class WristSyncWearApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = DefaultAppContainer(this)
        container.notificationHelper.ensureNotificationChannels()
        container.applicationScope.launch {
            container.timerSyncEngine.reconcileWithPeer()
            container.presetSyncReceiver.reconcilePresetsAndSoundsFromPeer()
        }
    }
}
