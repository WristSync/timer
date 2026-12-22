package com.dev.wristsynctimer.complication

import android.app.Application
import android.app.PendingIntent
import androidx.wear.watchface.complications.data.ComplicationType
import androidx.wear.watchface.complications.data.LongTextComplicationData
import androidx.wear.watchface.complications.data.NoDataComplicationData
import androidx.wear.watchface.complications.data.PlainComplicationText
import androidx.wear.watchface.complications.data.RangedValueComplicationData
import androidx.wear.watchface.complications.data.ShortTextComplicationData
import androidx.wear.watchface.complications.data.TimeDifferenceComplicationText
import com.dev.wristsynctimer.R
import com.dev.wristsynctimer.presentation.MainActivity
import com.dev.wristsynctimer.shared.R as SharedR
import com.dev.wristsynctimer.shared.database.ActiveTimerEntity
import com.dev.wristsynctimer.shared.model.DeviceOrigin
import com.dev.wristsynctimer.shared.model.TimerStatus
import com.dev.wristsynctimer.shared.timer.TimerIntentContracts
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class TimerComplicationDataSourceServiceTest {

    private lateinit var service: TimerComplicationDataSourceService
    private val nowEpochMs = 1_000_000L
    private val nowInstant: Instant = Instant.ofEpochMilli(nowEpochMs)

    @Before
    fun setUp() {
        service = Robolectric.buildService(TimerComplicationDataSourceService::class.java)
            .create()
            .get()
    }

    @Test
    fun ringingFormatsAsZeroUsesAlertIconAndOpensRingingScreen() {
        val timer = timer(
            id = "ring-1",
            label = "Laundry",
            status = TimerStatus.RINGING,
            remainingMs = 0L,
        )
        val state = TimerComplicationState.Ringing(timer = timer, totalRingingCount = 1)

        val shortData = service.buildComplicationData(ComplicationType.SHORT_TEXT, state)
            as ShortTextComplicationData
        assertEquals("00:00", shortData.text.getTextAt(service.resources, nowInstant).toString())
        assertEquals("Done", shortData.title?.getTextAt(service.resources, nowInstant)?.toString())
        assertEquals(R.drawable.ic_notifications_active, shortData.monochromaticImage?.image?.resId)
        assertRingingTapIntent(shortData.tapAction, expectedTimerId = "ring-1")

        val longData = service.buildComplicationData(ComplicationType.LONG_TEXT, state)
            as LongTextComplicationData
        assertEquals("00:00 \u2022 Laundry", longData.text.getTextAt(service.resources, nowInstant).toString())
        assertEquals("Done", longData.title?.getTextAt(service.resources, nowInstant)?.toString())
        assertEquals(R.drawable.ic_notifications_active, longData.monochromaticImage?.image?.resId)
        assertRingingTapIntent(longData.tapAction, expectedTimerId = "ring-1")

        val rangedData = service.buildComplicationData(ComplicationType.RANGED_VALUE, state)
            as RangedValueComplicationData
        assertEquals(0f, rangedData.min, 0f)
        assertEquals(0f, rangedData.value, 0f)
        assertEquals(1f, rangedData.max, 0f)
        assertEquals("00:00", rangedData.text?.getTextAt(service.resources, nowInstant)?.toString())
        assertEquals("Done", rangedData.title?.getTextAt(service.resources, nowInstant)?.toString())
        assertEquals(R.drawable.ic_notifications_active, rangedData.monochromaticImage?.image?.resId)
        assertRingingTapIntent(rangedData.tapAction, expectedTimerId = "ring-1")
    }

    @Test
    fun runningUsesLiveCountdownIncludesLabelOnLongTextAndEscapesCarets() {
        val remainingMs = 252_000L // 04:12
        val originalDurationMs = 600_000L
        val endTimeEpochMs = nowEpochMs + remainingMs
        val timer = timer(
            id = "run-1",
            label = "Laundry",
            status = TimerStatus.RUNNING,
            originalDurationMs = originalDurationMs,
            remainingMs = remainingMs,
            endTimeEpochMs = endTimeEpochMs,
        )
        val state = TimerComplicationState.Running(
            timer = timer,
            endTimeEpochMs = endTimeEpochMs,
            remainingMs = remainingMs,
        )

        val shortData = service.buildComplicationData(ComplicationType.SHORT_TEXT, state)
            as ShortTextComplicationData
        assertTrue(shortData.text is TimeDifferenceComplicationText)
        assertEquals("04:12", shortData.text.getTextAt(service.resources, nowInstant).toString())
        assertEquals("Laundry", shortData.title?.getTextAt(service.resources, nowInstant)?.toString())
        assertEquals(SharedR.drawable.ic_notification_timer, shortData.monochromaticImage?.image?.resId)
        assertDefaultTapIntent(shortData.tapAction)

        val longData = service.buildComplicationData(ComplicationType.LONG_TEXT, state)
            as LongTextComplicationData
        assertTrue(longData.text is TimeDifferenceComplicationText)
        assertEquals("04:12 \u2022 Laundry", longData.text.getTextAt(service.resources, nowInstant).toString())
        assertEquals("Timer", longData.title?.getTextAt(service.resources, nowInstant)?.toString())
        assertEquals(SharedR.drawable.ic_notification_timer, longData.monochromaticImage?.image?.resId)
        assertDefaultTapIntent(longData.tapAction)

        val rangedData = service.buildComplicationData(ComplicationType.RANGED_VALUE, state)
            as RangedValueComplicationData
        assertTrue(rangedData.text is TimeDifferenceComplicationText)
        assertEquals("04:12", rangedData.text?.getTextAt(service.resources, nowInstant)?.toString())
        assertEquals(0f, rangedData.min, 0f)
        assertEquals(originalDurationMs.toFloat(), rangedData.max, 0f)
        assertEquals(remainingMs.toFloat(), rangedData.value, 0f)
        assertEquals(SharedR.drawable.ic_notification_timer, rangedData.monochromaticImage?.image?.resId)
        assertDefaultTapIntent(rangedData.tapAction)

        val caretState = state.copy(timer = timer.copy(label = "Pasta ^1"))
        val caretLongData = service.buildComplicationData(ComplicationType.LONG_TEXT, caretState)
            as LongTextComplicationData
        assertEquals(
            "04:12 \u2022 Pasta ^1",
            caretLongData.text.getTextAt(service.resources, nowInstant).toString(),
        )
    }

    @Test
    fun pausedShowsStaticRemainingTimeWithPauseIconAndLabelOnLongText() {
        val remainingMs = 252_000L // 04:12
        val originalDurationMs = 600_000L
        val timer = timer(
            id = "pause-1",
            label = "Laundry",
            status = TimerStatus.PAUSED,
            originalDurationMs = originalDurationMs,
            remainingMs = remainingMs,
        )
        val state = TimerComplicationState.Paused(timer = timer, remainingMs = remainingMs)

        val shortData = service.buildComplicationData(ComplicationType.SHORT_TEXT, state)
            as ShortTextComplicationData
        assertTrue(shortData.text is PlainComplicationText)
        assertEquals("04:12", shortData.text.getTextAt(service.resources, nowInstant).toString())
        assertEquals("Paused", shortData.title?.getTextAt(service.resources, nowInstant)?.toString())
        assertEquals(R.drawable.ic_pause, shortData.monochromaticImage?.image?.resId)
        assertDefaultTapIntent(shortData.tapAction)

        val longData = service.buildComplicationData(ComplicationType.LONG_TEXT, state)
            as LongTextComplicationData
        assertTrue(longData.text is PlainComplicationText)
        assertEquals("04:12 \u2022 Laundry", longData.text.getTextAt(service.resources, nowInstant).toString())
        assertEquals("Paused", longData.title?.getTextAt(service.resources, nowInstant)?.toString())
        assertEquals(R.drawable.ic_pause, longData.monochromaticImage?.image?.resId)
        assertDefaultTapIntent(longData.tapAction)

        val rangedData = service.buildComplicationData(ComplicationType.RANGED_VALUE, state)
            as RangedValueComplicationData
        assertTrue(rangedData.text is PlainComplicationText)
        assertEquals("04:12", rangedData.text?.getTextAt(service.resources, nowInstant)?.toString())
        assertEquals("Paused", rangedData.title?.getTextAt(service.resources, nowInstant)?.toString())
        assertEquals(0f, rangedData.min, 0f)
        assertEquals(originalDurationMs.toFloat(), rangedData.max, 0f)
        assertEquals(remainingMs.toFloat(), rangedData.value, 0f)
        assertEquals(R.drawable.ic_pause, rangedData.monochromaticImage?.image?.resId)
        assertDefaultTapIntent(rangedData.tapAction)
    }

    @Test
    fun formatShortDurationHandlesTenHoursAndAboveWithoutTruncatingSeconds() {
        assertEquals("04:12", service.formatShortDuration(252_000L))
        assertEquals("1:05:30", service.formatShortDuration(((1 * 3600) + (5 * 60) + 30) * 1_000L))
        val tenHoursFiveMinThirtySec = ((10 * 3600) + (5 * 60) + 30) * 1_000L
        assertEquals("10h05m", service.formatShortDuration(tenHoursFiveMinThirtySec))
        assertTrue(service.formatShortDuration(tenHoursFiveMinThirtySec).length <= ShortTextComplicationData.MAX_TEXT_LENGTH)
        val overHundredHours = ((105 * 3600) + (10 * 60)) * 1_000L
        assertEquals("105h", service.formatShortDuration(overHundredHours))
        assertTrue(service.formatShortDuration(overHundredHours).length <= ShortTextComplicationData.MAX_TEXT_LENGTH)
    }

    @Test
    fun idleDisplaysCleanFallbackAndOpensMainActivity() {
        val state = TimerComplicationState.Idle

        val shortData = service.buildComplicationData(ComplicationType.SHORT_TEXT, state)
            as ShortTextComplicationData
        assertEquals("--:--", shortData.text.getTextAt(service.resources, nowInstant).toString())
        assertEquals("Timer", shortData.title?.getTextAt(service.resources, nowInstant)?.toString())
        assertEquals(SharedR.drawable.ic_notification_timer, shortData.monochromaticImage?.image?.resId)
        assertDefaultTapIntent(shortData.tapAction)

        val longData = service.buildComplicationData(ComplicationType.LONG_TEXT, state)
            as LongTextComplicationData
        assertEquals("No active timer", longData.text.getTextAt(service.resources, nowInstant).toString())
        assertEquals("Timer", longData.title?.getTextAt(service.resources, nowInstant)?.toString())
        assertEquals(SharedR.drawable.ic_notification_timer, longData.monochromaticImage?.image?.resId)
        assertDefaultTapIntent(longData.tapAction)

        val rangedData = service.buildComplicationData(ComplicationType.RANGED_VALUE, state)
            as RangedValueComplicationData
        assertEquals("--:--", rangedData.text?.getTextAt(service.resources, nowInstant)?.toString())
        assertEquals("Timer", rangedData.title?.getTextAt(service.resources, nowInstant)?.toString())
        assertEquals(0f, rangedData.min, 0f)
        assertEquals(0f, rangedData.value, 0f)
        assertEquals(1f, rangedData.max, 0f)
        assertEquals(SharedR.drawable.ic_notification_timer, rangedData.monochromaticImage?.image?.resId)
        assertDefaultTapIntent(rangedData.tapAction)
    }

    @Test
    fun previewDataAndUnsupportedTypesBehaveAsExpected() {
        val shortPreview = service.getPreviewData(ComplicationType.SHORT_TEXT) as ShortTextComplicationData
        assertNull(shortPreview.tapAction)
        assertEquals(SharedR.drawable.ic_notification_timer, shortPreview.monochromaticImage?.image?.resId)

        val longPreview = service.getPreviewData(ComplicationType.LONG_TEXT) as LongTextComplicationData
        assertNull(longPreview.tapAction)
        assertEquals(SharedR.drawable.ic_notification_timer, longPreview.monochromaticImage?.image?.resId)

        val rangedPreview = service.getPreviewData(ComplicationType.RANGED_VALUE) as RangedValueComplicationData
        assertNull(rangedPreview.tapAction)
        assertEquals(SharedR.drawable.ic_notification_timer, rangedPreview.monochromaticImage?.image?.resId)
        assertEquals(0.5f, rangedPreview.value / rangedPreview.max, 0.001f)

        assertNull(service.getPreviewData(ComplicationType.SMALL_IMAGE))

        val unsupported = service.buildComplicationData(
            type = ComplicationType.SMALL_IMAGE,
            state = TimerComplicationState.Idle,
        )
        assertTrue(unsupported is NoDataComplicationData)
    }

    private fun assertRingingTapIntent(tapAction: PendingIntent?, expectedTimerId: String) {
        assertNotNull(tapAction)
        val intent = Shadows.shadowOf(tapAction).savedIntent
        assertEquals(MainActivity::class.java.name, intent.component?.className)
        assertTrue(intent.getBooleanExtra(TimerIntentContracts.EXTRA_OPEN_RINGING, false))
        assertEquals(expectedTimerId, intent.getStringExtra(TimerIntentContracts.EXTRA_TIMER_ID))
    }

    private fun assertDefaultTapIntent(tapAction: PendingIntent?) {
        assertNotNull(tapAction)
        val intent = Shadows.shadowOf(tapAction).savedIntent
        assertEquals(MainActivity::class.java.name, intent.component?.className)
        assertFalse(intent.getBooleanExtra(TimerIntentContracts.EXTRA_OPEN_RINGING, false))
        assertNull(intent.getStringExtra(TimerIntentContracts.EXTRA_TIMER_ID))
    }

    private fun timer(
        id: String,
        label: String,
        status: TimerStatus,
        originalDurationMs: Long = 120_000L,
        remainingMs: Long = 0L,
        endTimeEpochMs: Long? = null,
        updatedAtEpochMs: Long = nowEpochMs,
    ) = ActiveTimerEntity(
        timerId = id,
        label = label,
        originalDurationMs = originalDurationMs,
        remainingMs = remainingMs,
        endTimeEpochMs = endTimeEpochMs,
        status = status,
        originDevice = DeviceOrigin.WEAR,
        updatedAtEpochMs = updatedAtEpochMs,
    )
}
