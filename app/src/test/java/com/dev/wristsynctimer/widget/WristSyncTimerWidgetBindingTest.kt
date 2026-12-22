package com.dev.wristsynctimer.widget

import android.app.Activity
import android.app.Application
import android.appwidget.AppWidgetManager
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.widget.Chronometer
import android.widget.FrameLayout
import android.widget.TextView
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.dev.wristsynctimer.R
import com.dev.wristsynctimer.shared.database.ActiveTimerDao
import com.dev.wristsynctimer.shared.database.ActiveTimerEntity
import com.dev.wristsynctimer.shared.database.WristSyncDatabase
import com.dev.wristsynctimer.shared.model.DeviceOrigin
import com.dev.wristsynctimer.shared.model.TimerStatus
import java.time.Duration
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class WristSyncTimerWidgetBindingTest {

    private lateinit var app: Application
    private lateinit var database: WristSyncDatabase
    private lateinit var activeTimerDao: ActiveTimerDao

    private var fakeNowEpochMs = 1_700_000_000_000L

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(app, WristSyncDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        activeTimerDao = database.activeTimerDao()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun bindRunningRow_setsCountdownBaseFormatLabelAndWatchOriginDynamically() {
        var elapsedNowMs = 50_000L
        val watchTimer = timer(
            id = "run-watch",
            label = "Laundry",
            status = TimerStatus.RUNNING,
            endTime = fakeNowEpochMs + 252_000L, // 04:12
            originDevice = DeviceOrigin.WEAR,
        )
        val phoneTimer = timer(
            id = "run-phone",
            label = "Tea",
            status = TimerStatus.RUNNING,
            endTime = fakeNowEpochMs + 90_000L, // 01:30
            originDevice = DeviceOrigin.PHONE,
        )
        val factory = WristSyncTimerRemoteViewsFactory(
            context = app,
            rowLoader = {
                listOf(
                    WidgetTimerRow(watchTimer, WidgetTimerRowKind.RUNNING),
                    WidgetTimerRow(phoneTimer, WidgetTimerRowKind.RUNNING),
                )
            },
            epochClock = { fakeNowEpochMs },
            elapsedRealtimeClock = { elapsedNowMs },
        )
        factory.onDataSetChanged()

        val parent = FrameLayout(app)
        val watchView = factory.getViewAt(0).apply(app, parent)
        val watchChronometer = watchView.findViewById<Chronometer>(R.id.widget_timer_chronometer)
        assertTrue(watchChronometer.isCountDown)
        assertNull(watchChronometer.format)
        assertEquals(302_000L, watchChronometer.base)
        assertEquals("Laundry", watchView.findViewById<TextView>(R.id.widget_timer_label).text.toString())
        assertEquals(View.VISIBLE, watchView.findViewById<TextView>(R.id.widget_timer_meta).visibility)

        // Advance both clocks by 5s and verify getViewAt computes base dynamically from bind time.
        fakeNowEpochMs += 5_000L
        elapsedNowMs += 5_000L
        val phoneView = factory.getViewAt(1).apply(app, parent)
        val phoneChronometer = phoneView.findViewById<Chronometer>(R.id.widget_timer_chronometer)
        assertTrue(phoneChronometer.isCountDown)
        assertNull(phoneChronometer.format)
        assertEquals(elapsedNowMs + 85_000L, phoneChronometer.base)
        assertEquals("Tea", phoneView.findViewById<TextView>(R.id.widget_timer_label).text.toString())
        assertEquals(View.GONE, phoneView.findViewById<TextView>(R.id.widget_timer_meta).visibility)
    }

    @Test
    fun runningRowChronometer_ticksLiveAndContinuesTickingAfterRemoteViewsReapply() {
        val controller = Robolectric.buildActivity(Activity::class.java).create()
        val activity = controller.get()
        val container = FrameLayout(activity)
        activity.setContentView(container)
        controller.start().resume().visible()

        val initialElapsed = SystemClock.elapsedRealtime()
        var currentRows = listOf(
            WidgetTimerRow(
                timer = timer(
                    id = "run-1",
                    label = "Pasta",
                    status = TimerStatus.RUNNING,
                    endTime = fakeNowEpochMs + 252_200L, // 04:12 with 200ms headroom for attach
                ),
                kind = WidgetTimerRowKind.RUNNING,
            ),
        )
        val factory = WristSyncTimerRemoteViewsFactory(
            context = activity,
            rowLoader = { currentRows },
            epochClock = { fakeNowEpochMs },
            elapsedRealtimeClock = { SystemClock.elapsedRealtime() },
        )
        factory.onDataSetChanged()

        val rowView = factory.getViewAt(0).apply(activity, container)
        container.addView(rowView)
        rowView.dispatchWindowVisibilityChanged(View.VISIBLE)
        val chronometer = rowView.findViewById<Chronometer>(R.id.widget_timer_chronometer)
        assertTrue(chronometer.isCountDown)
        assertTrue(ReflectionHelpers.getField<Boolean>(chronometer, "mStarted"))
        assertTrue(ReflectionHelpers.getField<Boolean>(chronometer, "mVisible"))
        assertTrue(ReflectionHelpers.getField<Boolean>(chronometer, "mRunning"))
        assertEquals(initialElapsed + 252_200L, chronometer.base)
        assertEquals("04:12", chronometer.text.toString())

        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(1_300L))
        fakeNowEpochMs += 1_300L
        assertEquals("04:11", chronometer.text.toString())

        // Reapply a new running timer onto the same attached row (simulating ListView recycling).
        currentRows = listOf(
            WidgetTimerRow(
                timer = timer(
                    id = "run-2",
                    label = "Rice",
                    status = TimerStatus.RUNNING,
                    endTime = fakeNowEpochMs + 125_200L, // 02:05 with 200ms headroom
                ),
                kind = WidgetTimerRowKind.RUNNING,
            ),
        )
        factory.onDataSetChanged()
        val expectedReboundBase = SystemClock.elapsedRealtime() + 125_200L
        factory.getViewAt(0).reapply(activity, rowView)
        assertTrue(chronometer.isCountDown)
        assertTrue(ReflectionHelpers.getField<Boolean>(chronometer, "mStarted"))
        assertTrue(ReflectionHelpers.getField<Boolean>(chronometer, "mRunning"))
        assertEquals(expectedReboundBase, chronometer.base)
        assertEquals("02:05", chronometer.text.toString())

        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(1_300L))
        assertEquals("02:04", chronometer.text.toString())
    }

    @Test
    fun widgetUserPresentReceiver_refreshesOnlyWhenActiveWidgetsAndRunningTimerExist() = runTest {
        var refreshCount = 0
        val refresher = object : PhoneWidgetRefresher {
            override fun refreshWidgets() {
                refreshCount++
            }
        }

        // No widgets placed -> no refresh even with a running timer.
        activeTimerDao.upsert(timer("run-1", "Pasta", TimerStatus.RUNNING))
        WidgetUserPresentReceiver.handleUserPresent(
            hasActiveWidgets = { false },
            activeTimerDao = activeTimerDao,
            widgetRefresher = refresher,
        )
        assertEquals(0, refreshCount)

        // Widget placed + running timer -> refreshes.
        WidgetUserPresentReceiver.handleUserPresent(
            hasActiveWidgets = { true },
            activeTimerDao = activeTimerDao,
            widgetRefresher = refresher,
        )
        assertEquals(1, refreshCount)

        // Only paused / ringing timers -> does not refresh unnecessarily.
        activeTimerDao.deleteById("run-1")
        activeTimerDao.upsertAll(
            listOf(
                timer("pause-1", "Tea", TimerStatus.PAUSED, endTime = null, remaining = 60_000L),
                timer("ring-1", "Eggs", TimerStatus.RINGING, endTime = null, remaining = 0L),
            ),
        )
        WidgetUserPresentReceiver.handleUserPresent(
            hasActiveWidgets = { true },
            activeTimerDao = activeTimerDao,
            widgetRefresher = refresher,
        )
        assertEquals(1, refreshCount)
    }

    @Test
    fun refreshAllWidgets_doesNotRecreateWidgetShellUnlikeOnUpdate() {
        val manager = AppWidgetManager.getInstance(app)
        val shadowManager = Shadows.shadowOf(manager)
        shadowManager.setAlwaysRecreateViewsDuringUpdate(true)

        assertFalse(WristSyncTimerWidgetProvider.hasActiveWidgets(app))
        val widgetId = shadowManager.createWidget(
            WristSyncTimerWidgetProvider::class.java,
            R.layout.widget_wrist_sync_timer,
        )
        assertTrue(WristSyncTimerWidgetProvider.hasActiveWidgets(app))

        val provider = WristSyncTimerWidgetProvider()
        provider.onUpdate(app, manager, intArrayOf(widgetId))
        val viewAfterOnUpdate = shadowManager.getViewFor(widgetId)

        WristSyncTimerWidgetProvider.refreshAllWidgets(app)
        assertSame(viewAfterOnUpdate, shadowManager.getViewFor(widgetId))

        provider.onUpdate(app, manager, intArrayOf(widgetId))
        assertNotSame(viewAfterOnUpdate, shadowManager.getViewFor(widgetId))
    }

    private fun timer(
        id: String,
        label: String,
        status: TimerStatus,
        originalDuration: Long = 300_000L,
        remaining: Long = originalDuration,
        endTime: Long? = fakeNowEpochMs + originalDuration,
        originDevice: String = DeviceOrigin.PHONE,
    ) = ActiveTimerEntity(
        timerId = id,
        presetId = null,
        label = label,
        originalDurationMs = originalDuration,
        remainingMs = remaining,
        endTimeEpochMs = endTime,
        status = status,
        soundId = null,
        originDevice = originDevice,
        updatedAtEpochMs = fakeNowEpochMs,
    )
}
