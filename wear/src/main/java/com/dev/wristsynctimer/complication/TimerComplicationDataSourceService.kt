package com.dev.wristsynctimer.complication

import android.app.PendingIntent
import android.content.Intent
import android.graphics.drawable.Icon
import androidx.wear.watchface.complications.data.ComplicationData
import androidx.wear.watchface.complications.data.ComplicationText
import androidx.wear.watchface.complications.data.ComplicationType
import androidx.wear.watchface.complications.data.CountDownTimeReference
import androidx.wear.watchface.complications.data.LongTextComplicationData
import androidx.wear.watchface.complications.data.MonochromaticImage
import androidx.wear.watchface.complications.data.NoDataComplicationData
import androidx.wear.watchface.complications.data.PlainComplicationText
import androidx.wear.watchface.complications.data.RangedValueComplicationData
import androidx.wear.watchface.complications.data.ShortTextComplicationData
import androidx.wear.watchface.complications.data.TimeDifferenceComplicationText
import androidx.wear.watchface.complications.data.TimeDifferenceStyle
import androidx.wear.watchface.complications.datasource.ComplicationRequest
import androidx.wear.watchface.complications.datasource.SuspendingComplicationDataSourceService
import com.dev.wristsynctimer.R
import com.dev.wristsynctimer.WristSyncWearApplication
import com.dev.wristsynctimer.presentation.MainActivity
import com.dev.wristsynctimer.shared.R as SharedR
import com.dev.wristsynctimer.shared.database.ActiveTimerEntity
import com.dev.wristsynctimer.shared.model.DeviceOrigin
import com.dev.wristsynctimer.shared.model.TimerStatus
import com.dev.wristsynctimer.shared.timer.TimerIntentContracts
import com.dev.wristsynctimer.shared.timer.TimerTimeFormatter
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Watch face complication exposing a battery-friendly live countdown for the next-to-finish
 * `RUNNING` timer via [TimeDifferenceComplicationText], with clean fallbacks for ringing,
 * paused, and idle states.
 */
class TimerComplicationDataSourceService : SuspendingComplicationDataSourceService() {

    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationData? {
        val container = (application as WristSyncWearApplication).container
        val activeTimers = withContext(Dispatchers.IO) {
            container.activeTimerDao.getActiveTimers()
        }
        val state = TimerComplicationStateResolver.resolve(
            activeTimers = activeTimers,
            nowEpochMs = System.currentTimeMillis(),
        )
        return buildComplicationData(
            type = request.complicationType,
            state = state,
            tapAction = createTapPendingIntent(state),
            icon = createTimerMonochromaticImage(),
        )
    }

    override fun getPreviewData(type: ComplicationType): ComplicationData? {
        if (type !in SUPPORTED_TYPES) return null
        val now = System.currentTimeMillis()
        val previewTimer = ActiveTimerEntity(
            timerId = "preview-timer",
            presetId = null,
            label = getString(SharedR.string.timer_default_label),
            originalDurationMs = PREVIEW_DURATION_MS,
            remainingMs = PREVIEW_DURATION_MS,
            endTimeEpochMs = now + PREVIEW_DURATION_MS,
            status = TimerStatus.RUNNING,
            soundId = null,
            originDevice = DeviceOrigin.WEAR,
            updatedAtEpochMs = now,
        )
        val state = TimerComplicationState.Running(
            timer = previewTimer,
            endTimeEpochMs = now + PREVIEW_DURATION_MS,
            remainingMs = PREVIEW_DURATION_MS,
        )
        return buildComplicationData(
            type = type,
            state = state,
            tapAction = null,
            icon = createTimerMonochromaticImage(),
        )
    }

    internal fun buildComplicationData(
        type: ComplicationType,
        state: TimerComplicationState,
        tapAction: PendingIntent?,
        icon: MonochromaticImage?,
    ): ComplicationData = when (type) {
        ComplicationType.SHORT_TEXT -> buildShortText(state, tapAction, icon)
        ComplicationType.LONG_TEXT -> buildLongText(state, tapAction, icon)
        ComplicationType.RANGED_VALUE -> buildRangedValue(state, tapAction, icon)
        else -> NoDataComplicationData()
    }

    private fun buildShortText(
        state: TimerComplicationState,
        tapAction: PendingIntent?,
        icon: MonochromaticImage?,
    ): ShortTextComplicationData {
        val text: ComplicationText
        val title: ComplicationText?
        val contentDescription: ComplicationText

        when (state) {
            is TimerComplicationState.Running -> {
                val label = state.timer.label.ifBlank { getString(SharedR.string.timer_default_label) }
                text = countdownText(state.endTimeEpochMs, surroundingText = null)
                title = plainText(label.take(SHORT_TITLE_MAX_CHARS))
                contentDescription = plainText(getString(R.string.complication_running_cd, label))
            }
            is TimerComplicationState.Ringing -> {
                val label = state.timer.label.ifBlank { getString(SharedR.string.timer_default_label) }
                text = plainText(getString(R.string.complication_ringing_short))
                title = plainText(getString(R.string.complication_ringing_title))
                contentDescription = plainText(ringingContentDescription(label, state.totalRingingCount))
            }
            is TimerComplicationState.Paused -> {
                val label = state.timer.label.ifBlank { getString(SharedR.string.timer_default_label) }
                val formatted = TimerTimeFormatter.formatDuration(state.remainingMs)
                text = plainText(formatted.take(ShortTextComplicationData.MAX_TEXT_LENGTH))
                title = plainText(getString(R.string.complication_paused_title))
                contentDescription = plainText(
                    getString(R.string.complication_paused_cd, label, formatted),
                )
            }
            TimerComplicationState.Idle -> {
                text = plainText(getString(R.string.complication_idle_short))
                title = plainText(getString(R.string.complication_idle_title))
                contentDescription = plainText(getString(R.string.complication_idle_cd))
            }
        }

        return ShortTextComplicationData.Builder(
            text = text,
            contentDescription = contentDescription,
        )
            .setTitle(title)
            .setMonochromaticImage(icon)
            .setTapAction(tapAction)
            .build()
    }

    private fun buildLongText(
        state: TimerComplicationState,
        tapAction: PendingIntent?,
        icon: MonochromaticImage?,
    ): LongTextComplicationData {
        val text: ComplicationText
        val title: ComplicationText?
        val contentDescription: ComplicationText

        when (state) {
            is TimerComplicationState.Running -> {
                val label = state.timer.label.ifBlank { getString(SharedR.string.timer_default_label) }
                val escapedLabel = label.replace("^", "^^")
                text = countdownText(
                    endTimeEpochMs = state.endTimeEpochMs,
                    surroundingText = getString(R.string.complication_running_long_format, escapedLabel),
                )
                title = plainText(getString(R.string.complication_next_timer_label))
                contentDescription = plainText(getString(R.string.complication_running_cd, label))
            }
            is TimerComplicationState.Ringing -> {
                val label = state.timer.label.ifBlank { getString(SharedR.string.timer_default_label) }
                text = plainText(getString(R.string.complication_ringing_long_format, label))
                title = plainText(getString(R.string.complication_ringing_title))
                contentDescription = plainText(ringingContentDescription(label, state.totalRingingCount))
            }
            is TimerComplicationState.Paused -> {
                val label = state.timer.label.ifBlank { getString(SharedR.string.timer_default_label) }
                val formatted = TimerTimeFormatter.formatDuration(state.remainingMs)
                text = plainText(
                    getString(R.string.complication_paused_long_format, label, formatted),
                )
                title = plainText(getString(R.string.complication_paused_title))
                contentDescription = plainText(
                    getString(R.string.complication_paused_cd, label, formatted),
                )
            }
            TimerComplicationState.Idle -> {
                text = plainText(getString(R.string.complication_idle_long))
                title = plainText(getString(R.string.complication_idle_title))
                contentDescription = plainText(getString(R.string.complication_idle_cd))
            }
        }

        return LongTextComplicationData.Builder(
            text = text,
            contentDescription = contentDescription,
        )
            .setTitle(title)
            .setMonochromaticImage(icon)
            .setTapAction(tapAction)
            .build()
    }

    private fun buildRangedValue(
        state: TimerComplicationState,
        tapAction: PendingIntent?,
        icon: MonochromaticImage?,
    ): RangedValueComplicationData {
        val value: Float
        val max: Float
        val text: ComplicationText
        val title: ComplicationText?
        val contentDescription: ComplicationText

        when (state) {
            is TimerComplicationState.Running -> {
                val label = state.timer.label.ifBlank { getString(SharedR.string.timer_default_label) }
                val safeTotal = state.timer.originalDurationMs.takeIf { it > 0L } ?: 1L
                max = safeTotal.toFloat()
                value = state.remainingMs.coerceIn(0L, safeTotal).toFloat()
                text = countdownText(state.endTimeEpochMs, surroundingText = null)
                title = plainText(label.take(SHORT_TITLE_MAX_CHARS))
                contentDescription = plainText(getString(R.string.complication_running_cd, label))
            }
            is TimerComplicationState.Ringing -> {
                val label = state.timer.label.ifBlank { getString(SharedR.string.timer_default_label) }
                max = 1f
                value = 0f
                text = plainText(getString(R.string.complication_ringing_short))
                title = plainText(getString(R.string.complication_ringing_title))
                contentDescription = plainText(ringingContentDescription(label, state.totalRingingCount))
            }
            is TimerComplicationState.Paused -> {
                val label = state.timer.label.ifBlank { getString(SharedR.string.timer_default_label) }
                val safeTotal = state.timer.originalDurationMs.takeIf { it > 0L } ?: 1L
                val formatted = TimerTimeFormatter.formatDuration(state.remainingMs)
                max = safeTotal.toFloat()
                value = state.remainingMs.coerceIn(0L, safeTotal).toFloat()
                text = plainText(formatted.take(ShortTextComplicationData.MAX_TEXT_LENGTH))
                title = plainText(getString(R.string.complication_paused_title))
                contentDescription = plainText(
                    getString(R.string.complication_paused_cd, label, formatted),
                )
            }
            TimerComplicationState.Idle -> {
                max = 1f
                value = 0f
                text = plainText(getString(R.string.complication_idle_short))
                title = plainText(getString(R.string.complication_idle_title))
                contentDescription = plainText(getString(R.string.complication_idle_cd))
            }
        }

        return RangedValueComplicationData.Builder(
            value = value,
            min = 0f,
            max = max,
            contentDescription = contentDescription,
        )
            .setText(text)
            .setTitle(title)
            .setMonochromaticImage(icon)
            .setTapAction(tapAction)
            .build()
    }

    private fun countdownText(
        endTimeEpochMs: Long,
        surroundingText: String?,
    ): TimeDifferenceComplicationText = TimeDifferenceComplicationText.Builder(
        TimeDifferenceStyle.STOPWATCH,
        CountDownTimeReference(Instant.ofEpochMilli(endTimeEpochMs)),
    )
        .setDisplayAsNow(false)
        .apply {
            if (surroundingText != null) {
                setText(surroundingText)
            }
        }
        .build()

    private fun plainText(value: String): PlainComplicationText =
        PlainComplicationText.Builder(value).build()

    private fun ringingContentDescription(label: String, totalRingingCount: Int): String =
        if (totalRingingCount > 1) {
            getString(R.string.complication_ringing_multiple_cd, label, totalRingingCount - 1)
        } else {
            getString(R.string.complication_ringing_cd, label)
        }

    private fun createTimerMonochromaticImage(): MonochromaticImage =
        MonochromaticImage.Builder(
            Icon.createWithResource(this, SharedR.drawable.ic_notification_timer),
        ).build()

    private fun createTapPendingIntent(state: TimerComplicationState): PendingIntent {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            if (state is TimerComplicationState.Ringing) {
                data = TimerIntentContracts.timerActionDataUri("complication_ringing", state.timer.timerId)
                putExtra(TimerIntentContracts.EXTRA_OPEN_RINGING, true)
                putExtra(TimerIntentContracts.EXTRA_TIMER_ID, state.timer.timerId)
            }
        }
        return PendingIntent.getActivity(
            this,
            TAP_REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private companion object {
        const val TAP_REQUEST_CODE: Int = 3001
        const val SHORT_TITLE_MAX_CHARS: Int = 7
        const val PREVIEW_DURATION_MS: Long = 5L * 60L * 1_000L
        val SUPPORTED_TYPES = setOf(
            ComplicationType.SHORT_TEXT,
            ComplicationType.LONG_TEXT,
            ComplicationType.RANGED_VALUE,
        )
    }
}
