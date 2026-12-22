package com.dev.wristsynctimer.widget

import android.content.Context

/**
 * Triggers refreshes of active home screen widget instances in `:app`.
 */
interface PhoneWidgetRefresher {
    fun refreshWidgets()
}

class DefaultPhoneWidgetRefresher(context: Context) : PhoneWidgetRefresher {
    private val appContext: Context = context.applicationContext

    override fun refreshWidgets() {
        runCatching {
            WristSyncTimerWidgetProvider.refreshAllWidgets(appContext)
        }
    }
}
