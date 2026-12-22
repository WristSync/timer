package com.dev.wristsynctimer.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.RemoteViews
import com.dev.wristsynctimer.MainActivity
import com.dev.wristsynctimer.R
import com.dev.wristsynctimer.WristSyncApplication
import com.dev.wristsynctimer.shared.database.ActiveTimerDao
import com.dev.wristsynctimer.shared.model.TimerStatus
import com.dev.wristsynctimer.timer.TimerActionReceiver
import kotlinx.coroutines.launch

/**
 * Scrollable phone home screen widget displaying ringing, running (live `Chronometer`),
 * paused, and recent timers with direct controls wired through [TimerActionReceiver].
 */
class WristSyncTimerWidgetProvider : AppWidgetProvider() {

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == Intent.ACTION_USER_PRESENT) {
            refreshAllWidgets(context)
        }
    }

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        if (appWidgetIds.isEmpty()) return
        for (appWidgetId in appWidgetIds) {
            updateAppWidget(context, appWidgetManager, appWidgetId)
        }
        @Suppress("DEPRECATION")
        appWidgetManager.notifyAppWidgetViewDataChanged(appWidgetIds, R.id.widget_timer_list)
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle,
    ) {
        updateAppWidget(context, appWidgetManager, appWidgetId)
        @Suppress("DEPRECATION")
        appWidgetManager.notifyAppWidgetViewDataChanged(
            intArrayOf(appWidgetId),
            R.id.widget_timer_list,
        )
    }

    companion object {
        fun hasActiveWidgets(context: Context): Boolean {
            val appContext = context.applicationContext
            val appWidgetManager = AppWidgetManager.getInstance(appContext) ?: return false
            val component = ComponentName(appContext, WristSyncTimerWidgetProvider::class.java)
            return appWidgetManager.getAppWidgetIds(component).isNotEmpty()
        }

        fun refreshAllWidgets(context: Context) {
            val appContext = context.applicationContext
            val appWidgetManager = AppWidgetManager.getInstance(appContext) ?: return
            val component = ComponentName(appContext, WristSyncTimerWidgetProvider::class.java)
            val appWidgetIds = appWidgetManager.getAppWidgetIds(component)
            if (appWidgetIds.isEmpty()) return
            @Suppress("DEPRECATION")
            appWidgetManager.notifyAppWidgetViewDataChanged(appWidgetIds, R.id.widget_timer_list)
        }

        fun updateAppWidget(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int,
        ) {
            val views = RemoteViews(context.packageName, R.layout.widget_wrist_sync_timer)

            val serviceIntent = Intent(context, WristSyncTimerWidgetService::class.java).apply {
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
                data = Uri.parse(toUri(Intent.URI_INTENT_SCHEME))
            }
            @Suppress("DEPRECATION")
            views.setRemoteAdapter(R.id.widget_timer_list, serviceIntent)
            views.setEmptyView(R.id.widget_timer_list, R.id.widget_empty_view)

            val openAppIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val openAppPendingIntent = PendingIntent.getActivity(
                context,
                appWidgetId,
                openAppIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            views.setOnClickPendingIntent(R.id.widget_header, openAppPendingIntent)
            views.setOnClickPendingIntent(R.id.widget_empty_view, openAppPendingIntent)

            // Explicit target with unset action/data so Android 14+ mutable PendingIntent checks
            // pass while each row's fill-in intent supplies its own action and timerId extra.
            val actionTemplateIntent = Intent(context, TimerActionReceiver::class.java)
            val actionTemplatePendingIntent = PendingIntent.getBroadcast(
                context,
                appWidgetId,
                actionTemplateIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
            )
            views.setPendingIntentTemplate(R.id.widget_timer_list, actionTemplatePendingIntent)

            appWidgetManager.updateAppWidget(appWidgetId, views)
        }
    }
}

/**
 * Dynamically registered receiver that refreshes widget list rows when the user unlocks the phone
 * if at least one widget is placed and at least one timer is currently `RUNNING`, recovering any
 * `ListView` `Chronometer` paused by the launcher across screen-off/on cycles.
 */
internal class WidgetUserPresentReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Intent.ACTION_USER_PRESENT) return
        val appContext = context.applicationContext
        if (!WristSyncTimerWidgetProvider.hasActiveWidgets(appContext)) return
        val container = (appContext as? WristSyncApplication)?.container ?: return
        val pendingResult = goAsync()
        container.applicationScope.launch {
            try {
                handleUserPresent(
                    hasActiveWidgets = { WristSyncTimerWidgetProvider.hasActiveWidgets(appContext) },
                    activeTimerDao = container.activeTimerDao,
                    widgetRefresher = container.widgetRefresher,
                )
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        internal suspend fun handleUserPresent(
            hasActiveWidgets: () -> Boolean,
            activeTimerDao: ActiveTimerDao,
            widgetRefresher: PhoneWidgetRefresher,
        ) {
            if (!hasActiveWidgets()) return
            val hasRunningTimer = activeTimerDao.getActiveTimers()
                .any { it.status == TimerStatus.RUNNING }
            if (hasRunningTimer) {
                widgetRefresher.refreshWidgets()
            }
        }
    }
}
