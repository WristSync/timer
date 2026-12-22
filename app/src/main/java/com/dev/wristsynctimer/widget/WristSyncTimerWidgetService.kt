package com.dev.wristsynctimer.widget

import android.content.Context
import android.content.Intent
import android.os.Binder
import android.os.SystemClock
import android.view.View
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import com.dev.wristsynctimer.R
import com.dev.wristsynctimer.WristSyncApplication
import com.dev.wristsynctimer.shared.R as SharedR
import com.dev.wristsynctimer.shared.model.DeviceOrigin
import com.dev.wristsynctimer.shared.timer.TimerIntentContracts
import com.dev.wristsynctimer.shared.timer.TimerTimeFormatter
import com.dev.wristsynctimer.timer.TimerActionReceiver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking

/**
 * Provides scrollable `RemoteViews` rows for [WristSyncTimerWidgetProvider]'s `ListView`.
 */
class WristSyncTimerWidgetService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory =
        WristSyncTimerRemoteViewsFactory(applicationContext)
}

internal class WristSyncTimerRemoteViewsFactory(
    private val context: Context,
    private val rowLoader: suspend () -> List<WidgetTimerRow> = {
        val container = (context.applicationContext as? WristSyncApplication)?.container
        if (container != null) {
            TimerWidgetItemPlanner.loadRows(container.activeTimerDao)
        } else {
            emptyList()
        }
    },
    private val epochClock: () -> Long = System::currentTimeMillis,
    private val elapsedRealtimeClock: () -> Long = SystemClock::elapsedRealtime,
) : RemoteViewsService.RemoteViewsFactory {

    @Volatile
    private var rows: List<WidgetTimerRow> = emptyList()

    override fun onCreate() = Unit

    override fun onDataSetChanged() {
        val identityToken = Binder.clearCallingIdentity()
        try {
            rows = runBlocking(Dispatchers.IO) {
                rowLoader()
            }
        } finally {
            Binder.restoreCallingIdentity(identityToken)
        }
    }

    override fun onDestroy() {
        rows = emptyList()
    }

    override fun getCount(): Int = rows.size

    override fun getViewAt(position: Int): RemoteViews {
        val row = rows.getOrNull(position)
            ?: return RemoteViews(context.packageName, R.layout.widget_timer_row_recent)

        return when (row.kind) {
            WidgetTimerRowKind.RINGING -> bindRingingRow(row)
            WidgetTimerRowKind.RUNNING -> bindRunningRow(row)
            WidgetTimerRowKind.PAUSED -> bindPausedRow(row)
            WidgetTimerRowKind.RECENT -> bindRecentRow(row)
        }
    }

    override fun getLoadingView(): RemoteViews? = null

    override fun getViewTypeCount(): Int = WidgetTimerRowKind.entries.size

    override fun getItemId(position: Int): Long {
        val row = rows.getOrNull(position) ?: return position.toLong()
        return TimerWidgetItemPlanner.stableItemId(row)
    }

    override fun hasStableIds(): Boolean = true

    private fun bindRingingRow(row: WidgetTimerRow): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_timer_row_ringing)
        val label = row.timer.label.ifBlank { context.getString(SharedR.string.timer_default_label) }
        val durationText = TimerTimeFormatter.formatDuration(row.timer.originalDurationMs)
        val subtitle = if (row.timer.originDevice == DeviceOrigin.WEAR) {
            context.getString(R.string.widget_ringing_meta_watch_format, durationText)
        } else {
            context.getString(R.string.widget_ringing_meta_format, durationText)
        }
        val openIntent = createOpenAppFillInIntent(row.timerId)

        views.setTextViewText(R.id.widget_timer_label, label)
        views.setTextViewText(R.id.widget_timer_subtitle, subtitle)
        views.setOnClickFillInIntent(R.id.widget_row_root, openIntent)
        views.setOnClickFillInIntent(R.id.widget_row_content, openIntent)
        views.setOnClickFillInIntent(
            R.id.widget_btn_stop,
            createActionFillInIntent(TimerIntentContracts.ACTION_TIMER_DISMISS, row.timerId),
        )
        views.setOnClickFillInIntent(
            R.id.widget_btn_restart,
            createActionFillInIntent(TimerIntentContracts.ACTION_TIMER_RESTART, row.timerId),
        )
        return views
    }

    private fun bindRunningRow(row: WidgetTimerRow): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_timer_row_running)
        val label = row.timer.label.ifBlank { context.getString(SharedR.string.timer_default_label) }
        val chronometerBase = TimerWidgetItemPlanner.computeChronometerBaseElapsedMs(
            timer = row.timer,
            nowEpochMs = epochClock(),
            nowElapsedRealtimeMs = elapsedRealtimeClock(),
        )
        val openIntent = createOpenAppFillInIntent(row.timerId)

        views.setTextViewText(R.id.widget_timer_label, label)
        views.setChronometerCountDown(R.id.widget_timer_chronometer, true)
        views.setChronometer(R.id.widget_timer_chronometer, chronometerBase, null, false)
        views.setChronometer(R.id.widget_timer_chronometer, chronometerBase, null, true)
        if (row.timer.originDevice == DeviceOrigin.WEAR) {
            views.setViewVisibility(R.id.widget_timer_meta, View.VISIBLE)
            views.setTextViewText(
                R.id.widget_timer_meta,
                context.getString(R.string.timer_meta_from_watch),
            )
        } else {
            views.setViewVisibility(R.id.widget_timer_meta, View.GONE)
        }
        views.setOnClickFillInIntent(R.id.widget_row_root, openIntent)
        views.setOnClickFillInIntent(R.id.widget_row_content, openIntent)
        views.setOnClickFillInIntent(
            R.id.widget_btn_pause,
            createActionFillInIntent(TimerIntentContracts.ACTION_TIMER_PAUSE, row.timerId),
        )
        views.setOnClickFillInIntent(
            R.id.widget_btn_dismiss,
            createActionFillInIntent(TimerIntentContracts.ACTION_TIMER_DISMISS, row.timerId),
        )
        return views
    }

    private fun bindPausedRow(row: WidgetTimerRow): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_timer_row_paused)
        val label = row.timer.label.ifBlank { context.getString(SharedR.string.timer_default_label) }
        val remainingText = TimerTimeFormatter.formatDuration(row.timer.remainingMs)
        val statusText = if (row.timer.originDevice == DeviceOrigin.WEAR) {
            context.getString(R.string.widget_paused_watch_status)
        } else {
            context.getString(R.string.timer_status_paused_label)
        }
        val openIntent = createOpenAppFillInIntent(row.timerId)

        views.setTextViewText(R.id.widget_timer_label, label)
        views.setTextViewText(R.id.widget_timer_remaining, remainingText)
        views.setTextViewText(R.id.widget_timer_status, statusText)
        views.setOnClickFillInIntent(R.id.widget_row_root, openIntent)
        views.setOnClickFillInIntent(R.id.widget_row_content, openIntent)
        views.setOnClickFillInIntent(
            R.id.widget_btn_resume,
            createActionFillInIntent(TimerIntentContracts.ACTION_TIMER_RESUME, row.timerId),
        )
        views.setOnClickFillInIntent(
            R.id.widget_btn_dismiss,
            createActionFillInIntent(TimerIntentContracts.ACTION_TIMER_DISMISS, row.timerId),
        )
        return views
    }

    private fun bindRecentRow(row: WidgetTimerRow): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_timer_row_recent)
        val label = row.timer.label.ifBlank { context.getString(SharedR.string.timer_default_label) }
        val durationText = TimerTimeFormatter.formatDuration(row.timer.originalDurationMs)
        val metaText = if (row.timer.originDevice == DeviceOrigin.WEAR) {
            context.getString(R.string.widget_recent_meta_watch_format, durationText)
        } else {
            context.getString(R.string.widget_recent_meta_format, durationText)
        }
        val openIntent = createOpenAppFillInIntent(row.timerId)

        views.setTextViewText(R.id.widget_timer_label, label)
        views.setTextViewText(R.id.widget_timer_meta, metaText)
        views.setOnClickFillInIntent(R.id.widget_row_root, openIntent)
        views.setOnClickFillInIntent(R.id.widget_row_content, openIntent)
        views.setOnClickFillInIntent(
            R.id.widget_btn_restart,
            createActionFillInIntent(TimerActionReceiver.ACTION_TIMER_RESTART_RECENT, row.timerId),
        )
        return views
    }

    private fun createOpenAppFillInIntent(timerId: String): Intent = Intent().apply {
        action = TimerActionReceiver.ACTION_WIDGET_OPEN_APP
        putExtra(TimerIntentContracts.EXTRA_TIMER_ID, timerId)
    }

    private fun createActionFillInIntent(action: String, timerId: String): Intent = Intent().apply {
        this.action = action
        putExtra(TimerIntentContracts.EXTRA_TIMER_ID, timerId)
    }
}
