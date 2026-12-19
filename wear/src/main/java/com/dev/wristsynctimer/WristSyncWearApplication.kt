package com.dev.wristsynctimer

import android.app.Application

class WristSyncWearApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = DefaultAppContainer(this)
        container.notificationHelper.ensureNotificationChannels()
    }
}
