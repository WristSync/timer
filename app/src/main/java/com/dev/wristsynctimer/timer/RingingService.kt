package com.dev.wristsynctimer.timer

import android.app.ForegroundServiceStartNotAllowedException
import android.app.Notification
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.ServiceCompat
import com.dev.wristsynctimer.AppContainer
import com.dev.wristsynctimer.WristSyncApplication
import com.dev.wristsynctimer.shared.R as SharedR
import com.dev.wristsynctimer.shared.database.ActiveTimerEntity
import com.dev.wristsynctimer.shared.model.TimerStatus
import com.dev.wristsynctimer.shared.timer.RingingAudioController
import com.dev.wristsynctimer.shared.timer.TimerIntentContracts
import com.dev.wristsynctimer.shared.timer.TimerNotificationContracts
import com.dev.wristsynctimer.shared.timer.TimerRecoveryPlanner
import com.dev.wristsynctimer.timer.RingingForegroundServicePolicy.ForegroundServiceTypeCandidate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Foreground service responsible for ringing timers on `:app` with looping `USAGE_ALARM` audio,
 * vibration, partial wake lock, and immediate overlap replacement when a newer timer expires.
 *
 * On API 34+ with exact-alarm permission, promotes with `FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED`
 * (allowed directly from `BOOT_COMPLETED` on Android 15–17) and falls back to `mediaPlayback`.
 */
class RingingService : Service() {
    private lateinit var container: AppContainer
    private lateinit var audioController: RingingAudioController
    private val serviceJob = SupervisorJob()
    private val serviceScope = CoroutineScope(serviceJob + Dispatchers.Main.immediate)

    private var playbackJob: Job? = null
    private var currentTimerId: String? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        container = (application as WristSyncApplication).container
        container.notificationHelper.ensureNotificationChannels()
        audioController = RingingAudioController(
            context = applicationContext,
            customSoundDao = container.customSoundDao,
            soundFileStore = container.soundFileStore,
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        if (action == TimerIntentContracts.ACTION_RINGING_STOP) {
            stopRingingAndSelf()
            return START_NOT_STICKY
        }

        container.soundPreviewPlayer.stop()

        val requestedTimerId = intent?.getStringExtra(TimerIntentContracts.EXTRA_TIMER_ID)
        val requestedLabel = intent?.getStringExtra(TimerIntentContracts.EXTRA_TIMER_LABEL)
            ?.takeIf { it.isNotBlank() }
            ?: getString(SharedR.string.timer_default_label)
        val requestedCount = intent?.getIntExtra(TimerIntentContracts.EXTRA_RINGING_COUNT, 1)
            ?.coerceAtLeast(1)
            ?: 1
        val forceReplaceAudio = action != TimerIntentContracts.ACTION_RINGING_UPDATE

        val initialNotification = container.notificationHelper.buildRingingNotification(
            timerId = requestedTimerId,
            label = requestedLabel,
            totalRingingCount = requestedCount,
        )
        if (!promoteToForeground(initialNotification)) {
            isRingingActive = false
            container.notificationHelper.notifyRingingFallback(
                timerId = requestedTimerId,
                label = requestedLabel,
                totalRingingCount = requestedCount,
            )
            stopSelf(startId)
            return START_NOT_STICKY
        }
        isRingingActive = true

        playbackJob?.cancel()
        playbackJob = serviceScope.launch {
            val ringingTimers = container.activeTimerDao.getActiveTimers()
                .filter { it.status == TimerStatus.RINGING }
            if (!isActive) return@launch

            if (ringingTimers.isEmpty()) {
                stopRingingAndSelf()
                return@launch
            }

            val targetTimer = requestedTimerId
                ?.let { id -> ringingTimers.find { it.timerId == id } }
                ?: TimerRecoveryPlanner.selectPrimaryRingingTimer(ringingTimers)
                ?: ringingTimers.first()

            container.notificationHelper.notifyRinging(targetTimer, ringingTimers.size)

            val shouldStartOrReplace = targetTimer.timerId != currentTimerId ||
                (forceReplaceAudio && !audioController.isPlaying)
            if (shouldStartOrReplace) {
                container.soundPreviewPlayer.stop()
                currentTimerId = targetTimer.timerId
                audioController.startOrReplaceRinging(targetTimer.soundId)
            }
        }

        return START_NOT_STICKY
    }

    override fun onDestroy() {
        isRingingActive = false
        playbackJob?.cancel()
        playbackJob = null
        serviceScope.cancel()
        if (::audioController.isInitialized) {
            audioController.stopAll()
        }
        currentTimerId = null
        super.onDestroy()
    }

    private fun promoteToForeground(notification: Notification): Boolean {
        val candidates = RingingForegroundServicePolicy.selectForegroundServiceTypes(
            sdkInt = Build.VERSION.SDK_INT,
            canScheduleExactAlarms = container.exactAlarmHelper.canScheduleExactAlarms(),
        )

        for (candidate in candidates) {
            val serviceType = candidate.toPlatformServiceType()
            try {
                ServiceCompat.startForeground(
                    this,
                    TimerNotificationContracts.NOTIFICATION_ID_RINGING,
                    notification,
                    serviceType,
                )
                return true
            } catch (e: Exception) {
                val isRecoverable = e is SecurityException ||
                    (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                        e is ForegroundServiceStartNotAllowedException)
                if (isRecoverable) {
                    Log.w(
                        TAG,
                        "startForeground failed for type=$candidate; trying fallback if available",
                        e,
                    )
                } else {
                    throw e
                }
            }
        }
        return false
    }

    private fun ForegroundServiceTypeCandidate.toPlatformServiceType(): Int = when (this) {
        ForegroundServiceTypeCandidate.SYSTEM_EXEMPTED ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED
            } else {
                0
            }
        ForegroundServiceTypeCandidate.MEDIA_PLAYBACK ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            } else {
                0
            }
        ForegroundServiceTypeCandidate.NONE -> 0
    }

    private fun stopRingingAndSelf() {
        isRingingActive = false
        playbackJob?.cancel()
        playbackJob = null
        currentTimerId = null
        audioController.stopAll()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        container.notificationHelper.cancelRingingNotification()
        stopSelf()
    }

    companion object {
        private const val TAG = "RingingService"

        @Volatile
        var isRingingActive: Boolean = false
            private set

        fun createStartIntent(
            context: Context,
            timer: ActiveTimerEntity,
            totalRingingCount: Int,
        ): Intent = Intent(context, RingingService::class.java).apply {
            action = TimerIntentContracts.ACTION_RINGING_START
            putExtra(TimerIntentContracts.EXTRA_TIMER_ID, timer.timerId)
            putExtra(TimerIntentContracts.EXTRA_TIMER_LABEL, timer.label)
            putExtra(TimerIntentContracts.EXTRA_SOUND_ID, timer.soundId)
            putExtra(TimerIntentContracts.EXTRA_RINGING_COUNT, totalRingingCount)
        }

        fun createUpdateIntent(
            context: Context,
            timer: ActiveTimerEntity,
            totalRingingCount: Int,
        ): Intent = Intent(context, RingingService::class.java).apply {
            action = TimerIntentContracts.ACTION_RINGING_UPDATE
            putExtra(TimerIntentContracts.EXTRA_TIMER_ID, timer.timerId)
            putExtra(TimerIntentContracts.EXTRA_TIMER_LABEL, timer.label)
            putExtra(TimerIntentContracts.EXTRA_SOUND_ID, timer.soundId)
            putExtra(TimerIntentContracts.EXTRA_RINGING_COUNT, totalRingingCount)
        }

        fun createStopIntent(context: Context): Intent =
            Intent(context, RingingService::class.java).apply {
                action = TimerIntentContracts.ACTION_RINGING_STOP
            }
    }
}
